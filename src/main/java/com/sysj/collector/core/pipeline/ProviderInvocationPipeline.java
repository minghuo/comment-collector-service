package com.sysj.collector.core.pipeline;

import com.sysj.collector.core.provider.CommentProvider;
import com.sysj.collector.core.provider.support.UpstreamTransient;
import com.sysj.collector.core.router.DynamicProviderRouter;
import com.sysj.collector.domain.document.PlatformFeatureConfig.ProviderConfig;
import com.sysj.collector.exception.NonRetryableProviderException;
import com.sysj.collector.exception.ProviderInvocationException;
import com.sysj.collector.model.Comment;
import com.sysj.collector.model.CommentCollectRequest;
import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.CommonStatusEnum;

import jakarta.annotation.PostConstruct;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * 供应商调用管线（§9.2，借鉴 B-12/B-19）：把散落在门面里的横切关注点收敛成**显式装饰器链**。
 *
 * <pre>
 * Bulkhead → CircuitBreaker → Retry → RateLimit → Timeout → provider.fetchComments(request)
 * </pre>
 *
 * <p>装配顺序由各阶段的 {@link ProviderInvocationStage#order()} 决定（小的在外层），
 * Spring 注入全部阶段后在这里统一排序 —— 顺序是**代码里的常量**，不依赖 Bean 的注册顺序。
 *
 * <h3>职责边界</h3>
 * <ul>
 *   <li>管线只负责"把一次供应商调用打完"，返回供应商的原始 {@code CommonEntity}；
 *       <b>落库与结果组装不在管线内</b>（由门面负责），否则一次 Mongo 慢写会被算成供应商失败。</li>
 *   <li>统一成败判定（null / {@code status != STATUS_SUCCESS}）在管线内做：它必须在
 *       {@code toResult} 之外，因为门面的 {@code toResult} 同时承担落库职责（§9.4）。</li>
 *   <li>结果上报（熔断 + 自适应限速）唯一入口仍是
 *       {@link DynamicProviderRouter#markProviderOutcome}，由本类在 {@code finally} 里调用 ——
 *       但**只有真正触达供应商的调用才上报**：成功、失败、超时、上游返回失败状态都算；
 *       Bulkhead / 限流 / 熔断闸门的拒绝是我们自己的保护动作，不算（C-44，理由见 {@link #invoke}）。</li>
 * </ul>
 */
@Slf4j
@Component
public class ProviderInvocationPipeline {

    /** 管线总开关默认值（system_config 同名键可覆盖）：关闭时直接调用供应商（用于压测逐项隔离，见 §9.2）。 */
    @Value("${collector.pipeline.enabled:true}")
    private boolean enabledDefault;

    /** 全局单次调用超时默认值，毫秒；{@code providers[].timeout_ms} 优先。 */
    @Value("${collector.pipeline.timeout-ms:15000}")
    private long defaultTimeoutMsDefault;

    /** 全局默认并发上限默认值；{@code providers[].max_concurrency} 优先。0 = 不限。 */
    @Value("${collector.pipeline.default-max-concurrency:4}")
    private int defaultMaxConcurrencyDefault;

    private final DynamicProviderRouter router;
    private final List<ProviderInvocationStage> stages;
    private final com.sysj.collector.domain.service.SystemConfigService systemConfigService;

    public ProviderInvocationPipeline(DynamicProviderRouter router, List<ProviderInvocationStage> stages,
                                      com.sysj.collector.domain.service.SystemConfigService systemConfigService) {
        this.router = router;
        this.stages = stages == null ? List.of() : stages.stream()
                .sorted(Comparator.comparingInt(ProviderInvocationStage::order))
                .collect(Collectors.toList());
        this.systemConfigService = systemConfigService;
    }

    // ── 动态配置读取（system_config 覆盖 properties 默认，60s 缓存） ────────

    private boolean enabled() {
        return systemConfigService.getBool("collector.pipeline.enabled", enabledDefault);
    }

    private long defaultTimeoutMs() {
        return systemConfigService.getLong("collector.pipeline.timeout-ms", defaultTimeoutMsDefault);
    }

    private int defaultMaxConcurrency() {
        return (int) systemConfigService.getLong("collector.pipeline.default-max-concurrency",
                defaultMaxConcurrencyDefault);
    }

    @PostConstruct
    public void init() {
        log.info("供应商调用管线已装配: {} → provider.fetchComments | enabled={} timeout={}ms 默认并发上限={}",
                describeChain(), enabled(), defaultTimeoutMs(),
                defaultMaxConcurrency() <= 0 ? "不限" : String.valueOf(defaultMaxConcurrency()));
    }

    /**
     * 执行一次供应商调用（含全部横切阶段）。
     *
     * <p><b>只有真正触达供应商的调用才上报运行时状态（C-44）</b>：熔断闸门、限流、Bulkhead
     * 拒绝的都是**我们自己的保护动作**，供应商那边什么都没发生。若把它们计成"供应商失败"，
     * 就会出现最荒唐的因果倒置 —— 并发压力一大，Bulkhead 拒绝率升高，熔断器的失败率随之抬高，
     * 于是把一个**完全健康**的供应商熔断掉；自适应限速也会跟着降速，让压力更集中。
     * 因此用 {@code attempted} 区分"调用了但失败"（要上报）与"根本没调用"（不上报）。
     *
     * <p><b>上报的 latency 是供应商自己的耗时</b>（{@code fetchComments} 的墙钟，含供应商内部重试与翻页），
     * <b>不含</b> Bulkhead 排队、限流等待与重试退避 sleep —— 熔断器的慢调用判定与自适应限速都必须按前者：
     * 否则"我们自己让调用等了多久"会被记成"上游慢"，越排队越降速，形成自我恶化。
     *
     * @param request  采集请求
     * @param provider 该供应商的 DB 配置
     * @param impl     供应商实现
     * @return 供应商返回的原始结果（已通过统一成败判定）
     * @throws ProviderInvocationException 任一阶段拒绝或调用失败
     */
    public CommonEntity<Comment> invoke(CommentCollectRequest request, ProviderConfig provider, CommentProvider impl) {
        return invoke(request, provider, () -> impl.fetchComments(request));
    }

    /**
     * 评论入口：携带跨候选共享的真实尝试计数与整次采集 deadline（RV-003）。
     */
    public CommonEntity<Comment> invoke(CommentCollectRequest request, ProviderConfig provider,
                                        CommentProvider impl,
                                        AtomicInteger providerAttempts, int maxProviderAttempts,
                                        long deadlineAtMs) {
        return invoke(request, provider, () -> impl.fetchComments(request),
                providerAttempts, maxProviderAttempts, deadlineAtMs);
    }

    /**
     * 通用调用入口：任意功能（评论、账号历史，以及后续互动更新等）共用同一条管线。
     *
     * <p>与评论入口的唯一差别是"谁来发起调用"：评论入口把 {@link CommentProvider#fetchComments} 包成
     * {@link Supplier}，账号历史把 {@code AccountHistoryProvider#fetchHistory} 包成 {@link Supplier}，
     * 之后的 Bulkhead/熔断/限流/重试/限时、成败判定与运行时状态上报**完全一致**，
     * 不会出现"新功能自己写一套重试"的漂移。
     *
     * @param request  请求（只要求实现 {@link PipelineRequest}，提供平台码/功能码）
     * @param provider 该供应商的 DB 配置
     * @param call     真正触达供应商的调用（每次重试都会重新执行）
     * @return 供应商返回的原始结果（已通过统一成败判定）
     * @throws ProviderInvocationException 任一阶段拒绝或调用失败
     */
    public <T> T invoke(PipelineRequest request, ProviderConfig provider, Supplier<T> call) {
        return invoke(request, provider, call, new AtomicInteger(), 0, Long.MAX_VALUE);
    }

    /**
     * 通用调用入口（带跨候选预算）。
     *
     * @param providerAttempts    跨候选共享计数器；每次真实触达前 +1
     * @param maxProviderAttempts 累计上限；&lt;=0 不限制
     * @param deadlineAtMs        整次采集墙钟截止时刻；TimeoutStage 会把单次超时裁到剩余时间
     */
    public <T> T invoke(PipelineRequest request, ProviderConfig provider, Supplier<T> call,
                        AtomicInteger providerAttempts, int maxProviderAttempts, long deadlineAtMs) {
        InvocationContext ctx = newContext(request, provider, providerAttempts, maxProviderAttempts, deadlineAtMs);
        long started = System.nanoTime();
        boolean success = false;
        Throwable failure = null;
        // 供应商代码在限时阶段可能跑在别的线程上，因此这两个必须是跨线程可见的
        AtomicBoolean attempted = new AtomicBoolean(false);
        // -1 = 还没回填（例如超时后被取消，供应商线程来不及写）；0 = 真的亚毫秒
        AtomicLong providerLatencyMs = new AtomicLong(-1L);
        try {
            T entity = enabled()
                    ? runChain(ctx, () -> attempt(ctx, call, attempted, providerLatencyMs))
                    : attempt(ctx, call, attempted, providerLatencyMs);
            success = true;
            return entity;
        } catch (RuntimeException e) {
            failure = e;
            throw e;
        } catch (Error e) {
            failure = e;
            throw e;
        } finally {
            long chainMs = (System.nanoTime() - started) / 1_000_000L;
            long providerMs = providerLatencyMs.get();
            // 超时路径下供应商线程可能还没回填 → 退回整链墙钟（此时它必然不小于单次超时，用于慢调用判定是合理的）
            long latencyMs = providerMs >= 0 ? providerMs : chainMs;
            if (attempted.get()) {
                // Golaxy/尚亿间歇 500/空包：不计入熔断失败率，避免长翻页被瞬时空包打成 OPEN
                boolean reportSuccess = success || UpstreamTransient.isTransientFailure(failure);
                router.markProviderOutcome(ctx.platformCode(), ctx.featureCode(), provider, latencyMs, reportSuccess);
                if (log.isDebugEnabled()) {
                    log.debug("供应商调用结果: key={} success={} reportSuccess={} provider={}ms chain={}ms attempts={}/{}",
                            ctx.supplierKey(), success, reportSuccess, providerMs, chainMs,
                            ctx.providerAttemptsUsed(), maxProviderAttempts);
                }
            } else {
                log.debug("未触达供应商，跳过运行时状态上报: key={} 原因={}", ctx.supplierKey(),
                        success ? "?" : "被管线前置阶段拒绝");
            }
        }
    }

    /**
     * 真正发起一次供应商调用，并做统一成败判定。
     *
     * <p><b>成败判定必须在重试环**之内**</b>（这是 P2-8 验证时抓到的缺陷）：本项目**所有**供应商
     * 都用"返回 {@code status != STATUS_SUCCESS}"表达调用失败（上游 HTTP 失败、业务错误码等），
     * 把它们放在重试环之外，{@code providers[].max_retry} 就形同虚设 —— 一次都没重试过。
     * 放在环内则"上游返回失败状态"与"抛异常"享有同一条重试策略。
     *
     * <p>代价：确定性的业务失败（例如"链接不支持"）也会被重试 {@code max_retry} 次。
     * 调参建议见文档 §9.5：对失败多为确定性的供应商，把 {@code max_retry} 配小或配 0。
     */
    private <T> T attempt(InvocationContext ctx, Supplier<T> call, AtomicBoolean attempted,
                          AtomicLong providerLatencyMs) {
        if (!ctx.tryConsumeProviderAttempt()) {
            // NonRetryable：避免 RetryStage 对已耗尽预算反复空转
            throw new NonRetryableProviderException(ctx.providerKey(),
                    "跨候选供应商调用次数已耗尽（已用 "
                            + ctx.providerAttemptsUsed() + "/" + ctx.maxProviderAttempts() + "）");
        }
        attempted.set(true);
        long started = System.nanoTime();
        T entity;
        try {
            entity = call.get();
        } finally {
            // 只计"真正打到供应商"的那一段（供应商内部的重试与翻页都算在内），
            // 不含外层的排队、限流等待与退避 sleep
            providerLatencyMs.set((System.nanoTime() - started) / 1_000_000L);
        }
        validate(ctx, entity);
        return entity;
    }

    /**
     * 组装本次调用的上下文（配置缺省值在这里落地）。
     *
     * <p>解析口径与 §9.5 一致：{@code providers[].timeout_ms} 优先，缺失取全局；
     * {@code max_concurrency} 同理，且 {@code 0} 被当作"不限"而不是"默认值"（可显式关掉 Bulkhead）。
     */
    public InvocationContext newContext(PipelineRequest request, ProviderConfig provider) {
        return newContext(request, provider, new AtomicInteger(), 0, Long.MAX_VALUE);
    }

    public InvocationContext newContext(PipelineRequest request, ProviderConfig provider,
                                        AtomicInteger providerAttempts, int maxProviderAttempts,
                                        long deadlineAtMs) {
        Long configuredTimeout = provider.getTimeoutMs();
        long timeout = configuredTimeout != null ? configuredTimeout : defaultTimeoutMs();
        Integer configuredConcurrency = provider.getMaxConcurrency();
        int maxConcurrency = configuredConcurrency != null ? configuredConcurrency : defaultMaxConcurrency();
        return new InvocationContext(request, request.getPlatformCode(), request.getFeatureCode(),
                provider, timeout, maxConcurrency, Math.max(0, provider.getMaxRetry()),
                providerAttempts == null ? new AtomicInteger() : providerAttempts,
                maxProviderAttempts, deadlineAtMs);
    }

    /** 按 order 由外到内装配并执行。 */
    private <T> T runChain(InvocationContext ctx, Supplier<T> terminal) {
        Supplier<T> call = terminal;
        for (int i = stages.size() - 1; i >= 0; i--) {
            ProviderInvocationStage stage = stages.get(i);
            Supplier<T> next = call;
            call = () -> stage.invoke(ctx, next);
        }
        return call.get();
    }

    /**
     * 统一成败判定（§9.4）。
     *
     * <p>供应商有两种失败表达方式：抛异常、返回 {@code status != STATUS_SUCCESS}。
     * 二者都必须变成异常，否则会出现"不重试、不切换、还返回 success=true + 空列表"的错误行为。
     *
     * <p>其中 {@code STATUS_URL_ERROR}（链接不支持）与 {@code STATUS_PARAM}（参数缺失/内容已删除）
     * 属于<b>确定性失败</b>，同样的请求再发一次结果必然相同，因此抛
     * {@link NonRetryableProviderException}，由 {@code RetryStage} 直接上抛、不占重试次数、
     * 不重复消耗供应商 DPS 配额。
     */
    /**
     * 统一的结果判定。评论与账号历史等不同功能共用同一条链，因此只依赖
     * {@link CommonEntity} 的公共语义；非 CommonEntity 视为供应商实现错误。
     */
    private void validate(InvocationContext ctx, Object result) {
        if (result == null) {
            throw new ProviderInvocationException(ctx.providerKey(),
                    "供应商 [" + ctx.providerKey() + "] 返回 null");
        }
        if (!(result instanceof CommonEntity<?> entity)) {
            throw new ProviderInvocationException(ctx.providerKey(),
                    "供应商 [" + ctx.providerKey() + "] 返回类型非法: " + result.getClass().getName());
        }
        if (entity.getStatus() != CommonStatusEnum.STATUS_SUCCESS) {
            String detail = "供应商 [" + ctx.providerKey() + "] 返回失败状态: " + entity.getStatus()
                    + (entity.getMsg() == null ? "" : " / " + entity.getMsg());
            if (isDeterministic(entity.getStatus())) {
                throw new NonRetryableProviderException(ctx.providerKey(), detail);
            }
            throw new ProviderInvocationException(ctx.providerKey(), detail);
        }
    }

    /** 确定性失败：重试不会改变结果。 */
    private static boolean isDeterministic(CommonStatusEnum status) {
        return status == CommonStatusEnum.STATUS_URL_ERROR
                || status == CommonStatusEnum.STATUS_PARAM;
    }

    /** 已装配的链，形如 {@code Bulkhead → CircuitBreaker → …}（供启动日志与诊断接口）。 */
    public String describeChain() {
        if (stages.isEmpty()) {
            return "(未装配任何阶段)";
        }
        return stages.stream().map(ProviderInvocationStage::name).collect(Collectors.joining(" → "));
    }

    /** 已装配的阶段名（只读）。 */
    public List<String> stageNames() {
        return stages.stream().map(ProviderInvocationStage::name).collect(Collectors.toList());
    }

    public boolean isEnabled() {
        return enabled();
    }
}
