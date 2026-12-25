package com.sysj.collector.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 把 {@link CollectorDefaults} 注册为最低优先级属性源。
 *
 * <p>profile / 环境变量 / {@code application*.properties} 仍可覆盖；
 * 未覆盖时各组件 {@code @Value("${collector.…}")} 能解析到代码默认，
 * 不必再在 {@code application.properties} 里逐项抄写。
 */
public class CollectorDefaultsEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String PROPERTY_SOURCE_NAME = "collectorDefaults";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.getPropertySources().contains(PROPERTY_SOURCE_NAME)) {
            return;
        }
        environment.getPropertySources().addLast(new MapPropertySource(PROPERTY_SOURCE_NAME, defaultsMap()));
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    static Map<String, Object> defaultsMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("collector.task.queue-capacity", CollectorDefaults.QUEUE_CAPACITY);
        m.put("collector.task.consumer-threads", CollectorDefaults.CONSUMER_THREADS);
        m.put("collector.task.max-wait-minutes", CollectorDefaults.MAX_WAIT_MINUTES);
        m.put("collector.task.fair-quota-ratio", CollectorDefaults.FAIR_QUOTA_RATIO);
        m.put("collector.task.fair-quota-threshold", CollectorDefaults.FAIR_QUOTA_THRESHOLD);
        m.put("collector.task.fair-quota-high-priority-bound", CollectorDefaults.FAIR_QUOTA_HIGH_PRIORITY_BOUND);
        m.put("collector.task.fair-quota-batch-size", CollectorDefaults.FAIR_QUOTA_BATCH_SIZE);
        m.put("collector.task.sub-retry-max", CollectorDefaults.SUB_RETRY_MAX);
        m.put("collector.task.sub-retry-base-delay-ms", CollectorDefaults.SUB_RETRY_BASE_DELAY_MS);
        m.put("collector.task.sub-retry-max-delay-ms", CollectorDefaults.SUB_RETRY_MAX_DELAY_MS);
        m.put("collector.task.sub-retry-queue-reschedule-ms", CollectorDefaults.SUB_RETRY_QUEUE_RESCHEDULE_MS);
        m.put("collector.task.sub-retry-scan-limit", CollectorDefaults.SUB_RETRY_SCAN_LIMIT);
        m.put("collector.task.sub-retry-scan-ms", CollectorDefaults.SUB_RETRY_SCAN_MS);
        m.put("collector.task.sub-retry-initial-delay-ms", CollectorDefaults.SUB_RETRY_INITIAL_DELAY_MS);
        m.put("collector.task.auto-paging.enabled", CollectorDefaults.AUTO_PAGING_ENABLED);
        m.put("collector.task.auto-paging.max-pages", CollectorDefaults.AUTO_PAGING_MAX_PAGES);
        m.put("collector.task.auto-paging.sticky-max-retries", CollectorDefaults.AUTO_PAGING_STICKY_MAX_RETRIES);
        m.put("collector.task.per-user-inflight-limit", CollectorDefaults.PER_USER_INFLIGHT_LIMIT);
        m.put("collector.task.per-user-inflight-key-ttl-seconds", CollectorDefaults.PER_USER_INFLIGHT_KEY_TTL_SECONDS);
        m.put("collector.task.per-user-inflight-fail-closed", CollectorDefaults.PER_USER_INFLIGHT_FAIL_CLOSED);

        m.put("collector.queue.stream-high", CollectorDefaults.QUEUE_STREAM_HIGH);
        m.put("collector.queue.stream-low", CollectorDefaults.QUEUE_STREAM_LOW);
        m.put("collector.queue.group", CollectorDefaults.QUEUE_GROUP);
        m.put("collector.queue.block-ms", CollectorDefaults.QUEUE_BLOCK_MS);
        m.put("collector.queue.pending-drain-every", CollectorDefaults.QUEUE_PENDING_DRAIN_EVERY);
        m.put("collector.queue.claim-sweep-ms", CollectorDefaults.QUEUE_CLAIM_SWEEP_MS);
        m.put("collector.queue.claim-min-idle-ms", CollectorDefaults.QUEUE_CLAIM_MIN_IDLE_MS);
        m.put("collector.queue.processing-heartbeat-ms", CollectorDefaults.QUEUE_PROCESSING_HEARTBEAT_MS);
        m.put("collector.queue.execution-lease-ms", CollectorDefaults.QUEUE_EXECUTION_LEASE_MS);
        m.put("collector.queue.claim-budget-max-candidates", CollectorDefaults.QUEUE_CLAIM_BUDGET_MAX_CANDIDATES);
        m.put("collector.queue.claim-budget-provider-max-retry", CollectorDefaults.QUEUE_CLAIM_BUDGET_PROVIDER_MAX_RETRY);
        m.put("collector.queue.claim-budget-margin-ms", CollectorDefaults.QUEUE_CLAIM_BUDGET_MARGIN_MS);
        m.put("collector.queue.claim-budget-fail-fast", CollectorDefaults.QUEUE_CLAIM_BUDGET_FAIL_FAST);
        m.put("collector.queue.promotion-scan-ms", CollectorDefaults.QUEUE_PROMOTION_SCAN_MS);
        m.put("collector.queue.redis-probe-ms", CollectorDefaults.QUEUE_REDIS_PROBE_MS);
        m.put("collector.queue.fallback-drain-ms", CollectorDefaults.QUEUE_FALLBACK_DRAIN_MS);

        m.put("collector.circuit.enabled", CollectorDefaults.CIRCUIT_ENABLED);
        m.put("collector.circuit.redis-key-prefix", CollectorDefaults.CIRCUIT_REDIS_KEY_PREFIX);
        m.put("collector.circuit.failure-rate-threshold", CollectorDefaults.CIRCUIT_FAILURE_RATE_THRESHOLD);
        m.put("collector.circuit.slow-call-ms", CollectorDefaults.CIRCUIT_SLOW_CALL_MS);
        m.put("collector.circuit.slow-call-rate-threshold", CollectorDefaults.CIRCUIT_SLOW_CALL_RATE_THRESHOLD);
        m.put("collector.circuit.sliding-window-size", CollectorDefaults.CIRCUIT_SLIDING_WINDOW_SIZE);
        m.put("collector.circuit.minimum-calls", CollectorDefaults.CIRCUIT_MINIMUM_CALLS);
        m.put("collector.circuit.open-seconds", CollectorDefaults.CIRCUIT_OPEN_SECONDS);
        m.put("collector.circuit.half-open-calls", CollectorDefaults.CIRCUIT_HALF_OPEN_CALLS);
        m.put("collector.circuit.persist-interval-seconds", CollectorDefaults.CIRCUIT_PERSIST_INTERVAL_SECONDS);
        m.put("collector.circuit.max-ejection-percent", CollectorDefaults.CIRCUIT_MAX_EJECTION_PERCENT);
        m.put("collector.circuit.panic-threshold-percent", CollectorDefaults.CIRCUIT_PANIC_THRESHOLD_PERCENT);
        m.put("collector.circuit.panic-allowance-ttl-ms", CollectorDefaults.CIRCUIT_PANIC_ALLOWANCE_TTL_MS);
        m.put("collector.circuit.key-ttl-seconds", CollectorDefaults.CIRCUIT_KEY_TTL_SECONDS);

        m.put("collector.ratelimit.adaptive-enabled", CollectorDefaults.RATELIMIT_ADAPTIVE_ENABLED);
        m.put("collector.ratelimit.redis-key-prefix", CollectorDefaults.RATELIMIT_REDIS_KEY_PREFIX);
        m.put("collector.ratelimit.reject-timeout-ms", CollectorDefaults.RATELIMIT_REJECT_TIMEOUT_MS);
        m.put("collector.ratelimit.max-queue-wait-ms", CollectorDefaults.RATELIMIT_MAX_QUEUE_WAIT_MS);
        m.put("collector.ratelimit.warm-up-seconds", CollectorDefaults.RATELIMIT_WARM_UP_SECONDS);
        m.put("collector.ratelimit.persist-interval-seconds", CollectorDefaults.RATELIMIT_PERSIST_INTERVAL_SECONDS);
        m.put("collector.ratelimit.key-ttl-seconds", CollectorDefaults.RATELIMIT_KEY_TTL_SECONDS);

        m.put("collector.pipeline.enabled", CollectorDefaults.PIPELINE_ENABLED);
        m.put("collector.pipeline.bulkhead-enabled", CollectorDefaults.PIPELINE_BULKHEAD_ENABLED);
        m.put("collector.pipeline.timeout-enabled", CollectorDefaults.PIPELINE_TIMEOUT_ENABLED);
        m.put("collector.pipeline.timeout-ms", CollectorDefaults.PIPELINE_TIMEOUT_MS);
        m.put("collector.pipeline.default-max-concurrency", CollectorDefaults.PIPELINE_DEFAULT_MAX_CONCURRENCY);
        m.put("collector.pipeline.bulkhead-max-queue-wait-ms", CollectorDefaults.PIPELINE_BULKHEAD_MAX_QUEUE_WAIT_MS);
        m.put("collector.pipeline.timeout-threads", CollectorDefaults.PIPELINE_TIMEOUT_THREADS);
        m.put("collector.pipeline.timeout-per-supplier-threads", CollectorDefaults.PIPELINE_TIMEOUT_PER_SUPPLIER_THREADS);
        m.put("collector.pipeline.timeout-threads-refresh-ms", CollectorDefaults.PIPELINE_TIMEOUT_THREADS_REFRESH_MS);
        m.put("collector.pipeline.retry-backoff-base-ms", CollectorDefaults.PIPELINE_RETRY_BACKOFF_BASE_MS);
        m.put("collector.pipeline.collect-deadline-ms", CollectorDefaults.PIPELINE_COLLECT_DEADLINE_MS);
        m.put("collector.pipeline.max-provider-attempts-per-subtask", CollectorDefaults.PIPELINE_MAX_PROVIDER_ATTEMPTS);

        m.put("collector.recovery.enabled", CollectorDefaults.RECOVERY_ENABLED);
        m.put("collector.recovery.scan-on-startup", CollectorDefaults.RECOVERY_SCAN_ON_STARTUP);
        m.put("collector.recovery.stale-running-ms", CollectorDefaults.RECOVERY_STALE_RUNNING_MS);
        m.put("collector.recovery.orphan-scan-ms", CollectorDefaults.RECOVERY_ORPHAN_SCAN_MS);
        m.put("collector.recovery.orphan-scan-limit", CollectorDefaults.RECOVERY_ORPHAN_SCAN_LIMIT);
        m.put("collector.recovery.total-links-reconcile-ms", CollectorDefaults.RECOVERY_TOTAL_LINKS_RECONCILE_MS);
        m.put("collector.recovery.total-links-reconcile-limit", CollectorDefaults.RECOVERY_TOTAL_LINKS_RECONCILE_LIMIT);
        m.put("collector.recovery.total-links-reconcile-stale-ms", CollectorDefaults.RECOVERY_TOTAL_LINKS_RECONCILE_STALE_MS);
        m.put("collector.recovery.inflight-reconcile-ms", CollectorDefaults.RECOVERY_INFLIGHT_RECONCILE_MS);
        m.put("collector.recovery.inflight-reconcile-limit", CollectorDefaults.RECOVERY_INFLIGHT_RECONCILE_LIMIT);
        m.put("collector.sync.registry-ms", CollectorDefaults.SYNC_REGISTRY_MS);

        m.put("collector.callback.enabled", CollectorDefaults.CALLBACK_ENABLED);
        m.put("collector.callback.timeout-ms", CollectorDefaults.CALLBACK_TIMEOUT_MS);
        m.put("collector.callback.max-attempts", CollectorDefaults.CALLBACK_MAX_ATTEMPTS);

        m.put("collector.auth.enabled", CollectorDefaults.AUTH_ENABLED);
        m.put("collector.auth.header-name", CollectorDefaults.AUTH_HEADER_NAME);
        m.put("collector.auth.task-isolation-enabled", CollectorDefaults.AUTH_TASK_ISOLATION_ENABLED);
        m.put("collector.auth.queue-status-require-admin", CollectorDefaults.AUTH_QUEUE_STATUS_REQUIRE_ADMIN);
        m.put("collector.config.protect-writes", CollectorDefaults.CONFIG_PROTECT_WRITES);
        m.put("collector.api.expose-error-detail", CollectorDefaults.API_EXPOSE_ERROR_DETAIL);
        m.put("collector.bootstrap.enabled", CollectorDefaults.BOOTSTRAP_ENABLED);
        return m;
    }
}
