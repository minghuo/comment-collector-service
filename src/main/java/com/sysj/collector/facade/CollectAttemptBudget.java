package com.sysj.collector.facade;

import com.sysj.collector.domain.service.SystemConfigService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * 跨候选采集预算（与 {@link CommentCollectionFacade} 同口径）：
 * 整次墙钟 deadline + 真实触达次数上限。
 */
@Component
public class CollectAttemptBudget {

    @Value("${collector.pipeline.collect-deadline-ms:180000}")
    private long collectDeadlineMsDefault;

    @Value("${collector.pipeline.max-provider-attempts-per-subtask:6}")
    private int maxProviderAttemptsDefault;

    private final SystemConfigService systemConfigService;

    public CollectAttemptBudget(SystemConfigService systemConfigService) {
        this.systemConfigService = systemConfigService;
    }

    public long deadlineAtMs() {
        long ms = systemConfigService.getLong(
                "collector.pipeline.collect-deadline-ms", collectDeadlineMsDefault);
        return ms <= 0 ? Long.MAX_VALUE : System.currentTimeMillis() + ms;
    }

    /** &lt;=0 表示不限制。 */
    public int maxAttempts() {
        return systemConfigService.getInt(
                "collector.pipeline.max-provider-attempts-per-subtask", maxProviderAttemptsDefault);
    }

    public AtomicInteger newCounter() {
        return new AtomicInteger();
    }

    public boolean deadlineExceeded(long deadlineAtMs) {
        return System.currentTimeMillis() >= deadlineAtMs;
    }

    public boolean attemptsExhausted(AtomicInteger used, int maxAttempts) {
        return maxAttempts > 0 && used.get() >= maxAttempts;
    }
}
