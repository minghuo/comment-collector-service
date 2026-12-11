package com.sysj.collector.config;

import com.sysj.collector.domain.service.SystemConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 校验 {@code claim-min-idle-ms} 不小于估算出的最坏单次消费预算，避免 XCLAIM 抢走仍在执行的慢任务。
 *
 * <p>估算：{@code timeoutMs × (maxRetry+1) × maxCandidates + 退避总和 + 余量}。
 * 不满足时打 ERROR；{@code collector.queue.claim-budget-fail-fast=true} 时拒绝启动。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClaimBudgetValidator implements ApplicationRunner {

    private final SystemConfigService systemConfigService;

    @Value("${collector.queue.claim-min-idle-ms:600000}")
    private long claimMinIdleMsDefault;

    @Value("${collector.pipeline.timeout-ms:15000}")
    private long timeoutMsDefault;

    @Value("${collector.pipeline.retry-backoff-base-ms:500}")
    private long backoffBaseMsDefault;

    @Value("${collector.pipeline.collect-deadline-ms:180000}")
    private long collectDeadlineMsDefault;

    @Value("${collector.pipeline.max-provider-attempts-per-subtask:6}")
    private int maxProviderAttemptsDefault;

    @Value("${collector.task.sub-retry-max:2}")
    private int subRetryMaxDefault;

    /** 估算时假设的单功能最大候选数（无跨候选总尝试上限时的回退口径）。 */
    @Value("${collector.queue.claim-budget-max-candidates:4}")
    private int maxCandidates;

    /** 单供应商默认额外重试次数（估算用；真实值按供应商配置可能更大）。 */
    @Value("${collector.queue.claim-budget-provider-max-retry:2}")
    private int providerMaxRetry;

    @Value("${collector.queue.claim-budget-margin-ms:60000}")
    private long marginMs;

    @Value("${collector.queue.claim-budget-fail-fast:false}")
    private boolean failFast;

    @Override
    public void run(ApplicationArguments args) {
        long claimMinIdle = systemConfigService.getLong(
                "collector.queue.claim-min-idle-ms", claimMinIdleMsDefault);
        long timeoutMs = systemConfigService.getLong(
                "collector.pipeline.timeout-ms", timeoutMsDefault);
        long backoffBase = systemConfigService.getLong(
                "collector.pipeline.retry-backoff-base-ms", backoffBaseMsDefault);
        long collectDeadline = systemConfigService.getLong(
                "collector.pipeline.collect-deadline-ms", collectDeadlineMsDefault);
        int maxAttempts = systemConfigService.getInt(
                "collector.pipeline.max-provider-attempts-per-subtask", maxProviderAttemptsDefault);
        int subRetryMax = (int) systemConfigService.getLong(
                "collector.task.sub-retry-max", subRetryMaxDefault);

        // 单次 doCollect 上限：墙钟 deadline 与「尝试次数 × 单次超时」取较小者（再加退避余量）
        long attemptCap = maxAttempts > 0
                ? timeoutMs * (long) maxAttempts
                        + backoffBase * Math.max(0, maxAttempts - 1)
                : timeoutMs * (providerMaxRetry + 1L) * Math.max(1, maxCandidates)
                        + backoffBase * ((1L << Math.min(providerMaxRetry, 20)) - 1L)
                        * Math.max(1, maxCandidates);
        long perCollect = collectDeadline > 0 ? Math.min(collectDeadline, attemptCap) : attemptCap;
        // 子任务级重投会再次跑 doCollect
        long worstCase = perCollect * (subRetryMax + 1L) + marginMs;

        if (claimMinIdle >= worstCase) {
            log.info("claim 预算校验通过: claimMinIdle={}ms >= 估算最坏执行={}ms "
                            + "(collectDeadline={}ms maxAttempts={} timeout={}ms subRetry={} margin={}ms)",
                    claimMinIdle, worstCase, collectDeadline, maxAttempts, timeoutMs,
                    subRetryMax, marginMs);
            return;
        }

        String msg = String.format(
                "claim-min-idle-ms(%d) < 估算最坏执行预算(%d)：慢任务可能被 XCLAIM 重复执行。"
                        + "请调大 collector.queue.claim-min-idle-ms，或收紧 collect-deadline/尝试次数/子任务重投。"
                        + "（处理期心跳可缓解，但仍建议 claim 空闲阈值覆盖最坏预算）",
                claimMinIdle, worstCase);
        if (failFast) {
            log.error("claim 预算校验失败（fail-fast）: {}", msg);
            throw new IllegalStateException(msg);
        }
        log.error("claim 预算校验告警: {}", msg);
    }
}
