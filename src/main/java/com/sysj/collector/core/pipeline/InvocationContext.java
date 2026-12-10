package com.sysj.collector.core.pipeline;

import com.sysj.collector.domain.document.PlatformFeatureConfig.ProviderConfig;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * 一次供应商调用的不可变上下文（§8.1/§9.2）。
 *
 * <p>管线中的每个阶段都是**无状态单例**，所有"本次调用的差异"都从这个 record 里读 ——
 * 这样阶段可以安全地被多线程共享，也不会把配置缓存在阶段里（配置刷新后立即生效）。
 *
 * <p>数值解析口径（务必与设计文档 §9.5 保持一致）：
 * <ul>
 *   <li>{@code timeoutMs} = 单个供应商**一次尝试**的墙钟上限；优先取
 *       {@code providers[].timeout_ms}，缺失时取全局 {@code collector.pipeline.timeout-ms}。</li>
 *   <li>{@code maxConcurrency} = 该供应商的**在途调用上限**（Bulkhead）；0 表示不限。</li>
 *   <li>{@code maxRetry} = 额外重试次数（0 = 只调用一次），来自 {@code providers[].max_retry}。</li>
 *   <li>{@code providerAttempts} = 真实触达供应商的次数计数器（跨线程/跨候选共享），
 *       由管线在真正调用前递增。</li>
 *   <li>{@code maxProviderAttempts} = 跨候选累计尝试上限；&lt;=0 表示不额外限制。</li>
 *   <li>{@code deadlineAtMs} = 整次 doCollect 墙钟截止时刻；单次 timeout 会被裁到剩余时间。</li>
 * </ul>
 */
public record InvocationContext(
        PipelineRequest request,
        String platformCode,
        String featureCode,
        ProviderConfig provider,
        long timeoutMs,
        int maxConcurrency,
        int maxRetry,
        AtomicInteger providerAttempts,
        int maxProviderAttempts,
        long deadlineAtMs) {

    /** 测试/简写构造：无跨候选预算、无外部 deadline。 */
    public InvocationContext(PipelineRequest request,
                             String platformCode,
                             String featureCode,
                             ProviderConfig provider,
                             long timeoutMs,
                             int maxConcurrency,
                             int maxRetry) {
        this(request, platformCode, featureCode, provider, timeoutMs, maxConcurrency, maxRetry,
                new AtomicInteger(), 0, Long.MAX_VALUE);
    }

    /** 供应商 Bean 名。 */
    public String providerKey() {
        return provider.getProviderKey();
    }

    /** 供应商运行时状态 key：{@code platform:feature:provider}。 */
    public String supplierKey() {
        return platformCode + ":" + featureCode + ":" + provider.getProviderKey();
    }

    /**
     * 本次实际可用的单次超时：取配置 timeout 与剩余 deadline 的较小值。
     * 已过 deadline 时返回 &lt;=0，由 TimeoutStage 直接拒绝。
     */
    public long effectiveTimeoutMs() {
        long remaining = deadlineAtMs - System.currentTimeMillis();
        if (remaining <= 0L) {
            return 0L;
        }
        if (timeoutMs <= 0L) {
            return remaining;
        }
        return Math.min(timeoutMs, remaining);
    }

    /**
     * 消耗一次真实触达名额（在 fetchComments 之前调用）。
     *
     * @return false = 已达 {@code maxProviderAttempts}，调用方应停止重试/切换
     */
    public boolean tryConsumeProviderAttempt() {
        if (providerAttempts == null) {
            return true;
        }
        int used = providerAttempts.incrementAndGet();
        if (maxProviderAttempts > 0 && used > maxProviderAttempts) {
            providerAttempts.decrementAndGet();
            return false;
        }
        return true;
    }

    /** 已发生的真实供应商尝试次数。 */
    public int providerAttemptsUsed() {
        return providerAttempts == null ? 0 : providerAttempts.get();
    }

    /**
     * 整条重试链的墙钟预算（毫秒）—— 设计文档 §9.5 的公式：
     * {@code 单次调用超时 × (max_retry + 1) + 退避总和}。
     *
     * @param backoffBaseMs 退避基数（毫秒）；{@code <=0} 时按 500 兜底
     */
    public long totalBudgetMs(long backoffBaseMs) {
        if (timeoutMs <= 0) {
            return 0L;
        }
        long base = backoffBaseMs > 0 ? backoffBaseMs : 500L;
        long backoff = base * ((1L << Math.min(maxRetry, 20)) - 1L);
        return timeoutMs * (maxRetry + 1L) + backoff;
    }
}
