package com.sysj.collector.core.pipeline;

import com.sysj.collector.domain.service.SystemConfigService;
import com.sysj.collector.exception.ProviderInvocationException;
import com.sysj.collector.exception.ProviderTimeoutException;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * 单次调用限时（§9.5，借鉴 B-03）。
 *
 * <p>实现方式：把调用丢到<strong>按供应商分区</strong>的工作线程上，调用方 {@code Future.get(timeout)}。
 * 到点后 {@code cancel(true)}。
 *
 * <h3>全局天花板（RV-001）</h3>
 * 使用公平 {@link Semaphore} 在<strong>提交前</strong>取得全局许可，任务结束（含拒绝提交、超时后
 * 工作线程退出）时归还，避免 check-then-act 竞态导致跨供应商总并发超限。
 */
@Slf4j
@Component
public class TimeoutStage implements ProviderInvocationStage {

    private final SystemConfigService systemConfigService;

    @Value("${collector.pipeline.enabled:true}")
    private boolean pipelineEnabledDefault;

    @Value("${collector.pipeline.timeout-enabled:true}")
    private boolean timeoutEnabledDefault;

    /** 全局限时线程天花板；&lt;=0 表示按 CPU 自动（availableProcessors × 8，下限 64）。 */
    @Value("${collector.pipeline.timeout-threads:0}")
    private int configuredThreadsDefault;

    /** 供应商未配置 maxConcurrency 时，单供应商池默认上限。 */
    @Value("${collector.pipeline.timeout-per-supplier-threads:4}")
    private int perSupplierThreadsDefault;

    private final ConcurrentHashMap<String, ThreadPoolExecutor> pools = new ConcurrentHashMap<>();
    private final Object poolLock = new Object();
    private final Object globalPermitLock = new Object();
    private final AtomicInteger globalActive = new AtomicInteger();
    private final AtomicLong rejected = new AtomicLong();
    private final AtomicLong timedOut = new AtomicLong();
    private volatile int globalMaxThreads;
    /** 提交前取得、工作线程结束时归还；容量 = globalMaxThreads。 */
    private volatile Semaphore globalPermits;

    public TimeoutStage(SystemConfigService systemConfigService) {
        this.systemConfigService = systemConfigService;
    }

    private boolean pipelineEnabled() {
        return systemConfigService.getBool("collector.pipeline.enabled", pipelineEnabledDefault);
    }

    private boolean timeoutEnabled() {
        return systemConfigService.getBool("collector.pipeline.timeout-enabled", timeoutEnabledDefault);
    }

    private int configuredThreads() {
        return systemConfigService.getInt("collector.pipeline.timeout-threads", configuredThreadsDefault);
    }

    private int effectiveGlobalThreads() {
        int configured = configuredThreads();
        return configured > 0 ? configured : autoThreads();
    }

    private int perSupplierDefault() {
        return Math.max(1, systemConfigService.getInt(
                "collector.pipeline.timeout-per-supplier-threads", perSupplierThreadsDefault));
    }

    private static int autoThreads() {
        return Math.max(64, Runtime.getRuntime().availableProcessors() * 8);
    }

    @PostConstruct
    public void init() {
        this.globalMaxThreads = effectiveGlobalThreads();
        this.globalPermits = new Semaphore(globalMaxThreads, true);
        log.info("调用限时线程池: globalMax={}（{}）perSupplierDefault={} 队列=不排队 隔离=按供应商 全局许可=Semaphore",
                globalMaxThreads, configuredThreads() > 0 ? "来自配置" : "按 CPU 自动", perSupplierDefault());
    }

    @Scheduled(fixedDelayString = "${collector.pipeline.timeout-threads-refresh-ms:30000}")
    public void refreshPoolSize() {
        int target = effectiveGlobalThreads();
        if (target == globalMaxThreads) {
            return;
        }
        synchronized (globalPermitLock) {
            int previous = globalMaxThreads;
            if (target == previous) {
                return;
            }
            Semaphore permits = globalPermits;
            if (target > previous) {
                permits.release(target - previous);
            } else {
                permits.tryAcquire(previous - target);
            }
            globalMaxThreads = target;
            log.info("调用限时全局天花板热更新: {} → {}（已占用许可约 {}，available={}）",
                    previous, target, previous - permits.availablePermits(), permits.availablePermits());
        }
    }

    @PreDestroy
    public void shutdown() {
        for (Map.Entry<String, ThreadPoolExecutor> e : pools.entrySet()) {
            e.getValue().shutdownNow();
        }
        pools.clear();
    }

    @Override
    public int order() {
        return Stages.TIMEOUT;
    }

    @Override
    public String name() {
        return "Timeout";
    }

    @Override
    public <T> T invoke(InvocationContext ctx, Supplier<T> next) {
        if (!pipelineEnabled() || !timeoutEnabled() || ctx.timeoutMs() <= 0) {
            return next.get();
        }

        long waitMs = ctx.effectiveTimeoutMs();
        if (waitMs <= 0L) {
            rejected.incrementAndGet();
            throw ProviderTimeoutException.singleCall(ctx.providerKey(), ctx.timeoutMs());
        }

        Semaphore permits = globalPermits;
        if (!permits.tryAcquire()) {
            rejected.incrementAndGet();
            throw new ProviderInvocationException(ctx.providerKey(),
                    "供应商 [" + ctx.providerKey() + "] 调用被拒：限时线程全局天花板已满（max="
                            + globalMaxThreads + "，available=" + permits.availablePermits() + "）");
        }

        // 许可只释放一次：工作线程正常结束 / 提交被拒 / cancel 后确认从未进入 callable
        AtomicBoolean released = new AtomicBoolean(false);
        AtomicBoolean entered = new AtomicBoolean(false);
        Runnable releaseOnce = () -> {
            if (released.compareAndSet(false, true)) {
                permits.release();
            }
        };

        ThreadPoolExecutor executor = poolFor(ctx.supplierKey(), ctx.maxConcurrency());
        Future<T> future;
        try {
            future = executor.submit(() -> {
                entered.set(true);
                globalActive.incrementAndGet();
                try {
                    return next.get();
                } finally {
                    globalActive.decrementAndGet();
                    releaseOnce.run();
                }
            });
        } catch (RejectedExecutionException ree) {
            releaseOnce.run();
            rejected.incrementAndGet();
            throw new ProviderInvocationException(ctx.providerKey(),
                    "供应商 [" + ctx.providerKey() + "] 调用被拒：供应商限时池已满（maxThreads="
                            + executor.getMaximumPoolSize() + "，活跃 " + executor.getActiveCount()
                            + "）—— 通常是该下游卡死导致线程滞留", ree);
        }

        try {
            return future.get(waitMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException te) {
            future.cancel(true);
            reclaimIfNeverStarted(entered, releaseOnce);
            timedOut.incrementAndGet();
            throw ProviderTimeoutException.singleCall(ctx.providerKey(), waitMs);
        } catch (InterruptedException ie) {
            future.cancel(true);
            reclaimIfNeverStarted(entered, releaseOnce);
            Thread.currentThread().interrupt();
            throw new ProviderInvocationException(ctx.providerKey(),
                    "供应商 [" + ctx.providerKey() + "] 调用被中断（服务正在停机或任务已取消）", ie);
        } catch (ExecutionException ee) {
            // 工作线程已结束并在 finally 归还许可
            throw unwrap(ctx, ee);
        }
    }

    /**
     * cancel 后若 callable 从未进入（FutureTask 在 CANCELLED 状态下直接返回），
     * 工作线程 finally 不会执行 → 这里补归还，避免全局许可永久泄漏。
     */
    private static void reclaimIfNeverStarted(AtomicBoolean entered, Runnable releaseOnce) {
        if (!entered.get()) {
            // 短暂让出，降低"刚进入 callable 尚未 set entered"的误判；误判时 CAS 双释放由 releaseOnce 防住，
            // 最坏短暂超发 1，优于永久泄漏。
            Thread.yield();
            if (!entered.get()) {
                releaseOnce.run();
            }
        }
    }

    /**
     * 按供应商取/建有界池：上限 = max(1, maxConcurrency)；未配置并发时用 per-supplier 默认。
     * 池大小不超过全局天花板。
     */
    private ThreadPoolExecutor poolFor(String supplierKey, int maxConcurrency) {
        ThreadPoolExecutor existing = pools.get(supplierKey);
        int desired = Math.max(1, maxConcurrency > 0 ? maxConcurrency : perSupplierDefault());
        desired = Math.min(desired, Math.max(1, globalMaxThreads));
        if (existing != null && existing.getMaximumPoolSize() == desired) {
            return existing;
        }
        synchronized (poolLock) {
            ThreadPoolExecutor current = pools.get(supplierKey);
            if (current != null && current.getMaximumPoolSize() == desired) {
                return current;
            }
            if (current != null) {
                try {
                    current.setMaximumPoolSize(desired);
                    log.info("供应商限时池上限热更新: key={} → {}", supplierKey, desired);
                    return current;
                } catch (IllegalArgumentException e) {
                    log.warn("供应商限时池调整失败，重建: key={} error={}", supplierKey, e.getMessage());
                    current.shutdown();
                }
            }
            AtomicInteger seq = new AtomicInteger();
            String prefix = "collector-provider-" + supplierKey.replace(':', '-') + "-";
            ThreadFactory factory = r -> {
                Thread t = new Thread(r, prefix + seq.incrementAndGet());
                t.setDaemon(true);
                return t;
            };
            ThreadPoolExecutor created = new ThreadPoolExecutor(0, desired, 60L, TimeUnit.SECONDS,
                    new SynchronousQueue<>(), factory, new ThreadPoolExecutor.AbortPolicy());
            created.allowCoreThreadTimeOut(true);
            pools.put(supplierKey, created);
            log.info("供应商限时池初始化: key={} maxThreads={}", supplierKey, desired);
            return created;
        }
    }

    private RuntimeException unwrap(InvocationContext ctx, ExecutionException ee) {
        Throwable cause = ee.getCause() == null ? ee : ee.getCause();
        if (cause instanceof RuntimeException re) {
            return re;
        }
        if (cause instanceof Error err) {
            throw err;
        }
        return new ProviderInvocationException(ctx.providerKey(),
                "供应商 [" + ctx.providerKey() + "] 调用失败: " + cause.getMessage(), cause);
    }

    public long rejectedCount() {
        return rejected.get();
    }

    public long timeoutCount() {
        return timedOut.get();
    }

    public int activeCount() {
        return globalActive.get();
    }

    public int maxThreads() {
        return globalMaxThreads;
    }

    /** 测试/观测：当前仍可取得的全局许可数。 */
    public int availableGlobalPermits() {
        Semaphore permits = globalPermits;
        return permits == null ? 0 : permits.availablePermits();
    }
}
