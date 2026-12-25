package com.sysj.collector.config;

/**
 * 采集侧可调参数的代码默认值（单一来源）。
 *
 * <p>{@code application.properties} 不再逐项罗列这些键；未在 profile / 环境变量 /
 * {@code system_config} 中覆盖时，由各处 {@code @Value("${…:默认}")} 与
 * {@link com.sysj.collector.domain.service.ConfigBootstrapService} 播种值落到本类常量。
 *
 * <p>改默认时：同步本类、对应 {@code @Value} 缺省、以及自举种子（若有）。
 */
public final class CollectorDefaults {

    private CollectorDefaults() {
    }

    // ── task / queue ────────────────────────────────────────────────────────
    public static final int QUEUE_CAPACITY = 10_000;
    /** &lt;=0 = CPU×2 */
    public static final int CONSUMER_THREADS = 0;
    public static final int MAX_WAIT_MINUTES = 30;
    public static final double FAIR_QUOTA_RATIO = 0.3;
    public static final double FAIR_QUOTA_THRESHOLD = 0.7;
    public static final int FAIR_QUOTA_HIGH_PRIORITY_BOUND = 500;
    public static final int FAIR_QUOTA_BATCH_SIZE = 20;
    public static final int SUB_RETRY_MAX = 2;
    public static final long SUB_RETRY_BASE_DELAY_MS = 2_000L;
    public static final long SUB_RETRY_MAX_DELAY_MS = 600_000L;
    public static final long SUB_RETRY_QUEUE_RESCHEDULE_MS = 30_000L;
    public static final int SUB_RETRY_SCAN_LIMIT = 200;
    public static final long SUB_RETRY_SCAN_MS = 15_000L;
    public static final long SUB_RETRY_INITIAL_DELAY_MS = 20_000L;
    public static final boolean AUTO_PAGING_ENABLED = false;
    public static final int AUTO_PAGING_MAX_PAGES = 10;
    /** Golaxy 瞬时 500/空包同游标软续采次数上限 */
    public static final int AUTO_PAGING_STICKY_MAX_RETRIES = 3;
    public static final int PER_USER_INFLIGHT_LIMIT = 0;
    public static final long PER_USER_INFLIGHT_KEY_TTL_SECONDS = 604_800L;
    public static final boolean PER_USER_INFLIGHT_FAIL_CLOSED = false;

    public static final String QUEUE_STREAM_HIGH = "collector:tasks:high";
    public static final String QUEUE_STREAM_LOW = "collector:tasks:low";
    public static final String QUEUE_GROUP = "collector-consumers";
    public static final long QUEUE_BLOCK_MS = 5_000L;
    public static final int QUEUE_PENDING_DRAIN_EVERY = 25;
    public static final long QUEUE_CLAIM_SWEEP_MS = 60_000L;
    public static final long QUEUE_CLAIM_MIN_IDLE_MS = 600_000L;
    public static final long QUEUE_PROCESSING_HEARTBEAT_MS = 30_000L;
    public static final long QUEUE_EXECUTION_LEASE_MS = 120_000L;
    public static final int QUEUE_CLAIM_BUDGET_MAX_CANDIDATES = 4;
    public static final int QUEUE_CLAIM_BUDGET_PROVIDER_MAX_RETRY = 2;
    public static final long QUEUE_CLAIM_BUDGET_MARGIN_MS = 60_000L;
    public static final boolean QUEUE_CLAIM_BUDGET_FAIL_FAST = false;
    public static final long QUEUE_PROMOTION_SCAN_MS = 60_000L;
    public static final long QUEUE_REDIS_PROBE_MS = 10_000L;
    public static final long QUEUE_FALLBACK_DRAIN_MS = 5_000L;

    // ── circuit ─────────────────────────────────────────────────────────────
    public static final boolean CIRCUIT_ENABLED = true;
    public static final String CIRCUIT_REDIS_KEY_PREFIX = "collector:circuit";
    public static final int CIRCUIT_FAILURE_RATE_THRESHOLD = 50;
    public static final long CIRCUIT_SLOW_CALL_MS = 10_000L;
    public static final int CIRCUIT_SLOW_CALL_RATE_THRESHOLD = 80;
    public static final int CIRCUIT_SLIDING_WINDOW_SIZE = 20;
    public static final int CIRCUIT_MINIMUM_CALLS = 5;
    public static final int CIRCUIT_OPEN_SECONDS = 60;
    public static final int CIRCUIT_HALF_OPEN_CALLS = 3;
    public static final int CIRCUIT_PERSIST_INTERVAL_SECONDS = 30;
    public static final int CIRCUIT_MAX_EJECTION_PERCENT = 100;
    public static final int CIRCUIT_PANIC_THRESHOLD_PERCENT = 0;
    public static final long CIRCUIT_PANIC_ALLOWANCE_TTL_MS = 5_000L;
    public static final long CIRCUIT_KEY_TTL_SECONDS = 86_400L;

    // ── ratelimit ───────────────────────────────────────────────────────────
    public static final boolean RATELIMIT_ADAPTIVE_ENABLED = true;
    public static final String RATELIMIT_REDIS_KEY_PREFIX = "collector:ratelimit";
    public static final long RATELIMIT_REJECT_TIMEOUT_MS = 500L;
    public static final long RATELIMIT_MAX_QUEUE_WAIT_MS = 2_000L;
    public static final int RATELIMIT_WARM_UP_SECONDS = 30;
    public static final int RATELIMIT_PERSIST_INTERVAL_SECONDS = 30;
    public static final long RATELIMIT_KEY_TTL_SECONDS = 86_400L;

    // ── pipeline ────────────────────────────────────────────────────────────
    public static final boolean PIPELINE_ENABLED = true;
    public static final boolean PIPELINE_BULKHEAD_ENABLED = true;
    public static final boolean PIPELINE_TIMEOUT_ENABLED = true;
    public static final long PIPELINE_TIMEOUT_MS = 15_000L;
    public static final int PIPELINE_DEFAULT_MAX_CONCURRENCY = 4;
    public static final long PIPELINE_BULKHEAD_MAX_QUEUE_WAIT_MS = 5_000L;
    /** &lt;=0 = CPU×8，下限 64 */
    public static final int PIPELINE_TIMEOUT_THREADS = 0;
    public static final int PIPELINE_TIMEOUT_PER_SUPPLIER_THREADS = 4;
    public static final long PIPELINE_TIMEOUT_THREADS_REFRESH_MS = 30_000L;
    public static final long PIPELINE_RETRY_BACKOFF_BASE_MS = 500L;
    public static final long PIPELINE_COLLECT_DEADLINE_MS = 180_000L;
    public static final int PIPELINE_MAX_PROVIDER_ATTEMPTS = 6;

    // ── recovery / sync / callback ──────────────────────────────────────────
    public static final boolean RECOVERY_ENABLED = true;
    public static final boolean RECOVERY_SCAN_ON_STARTUP = true;
    public static final long RECOVERY_STALE_RUNNING_MS = 600_000L;
    public static final long RECOVERY_ORPHAN_SCAN_MS = 60_000L;
    public static final int RECOVERY_ORPHAN_SCAN_LIMIT = 100;
    public static final long RECOVERY_TOTAL_LINKS_RECONCILE_MS = 300_000L;
    public static final int RECOVERY_TOTAL_LINKS_RECONCILE_LIMIT = 50;
    public static final long RECOVERY_TOTAL_LINKS_RECONCILE_STALE_MS = 120_000L;
    public static final long RECOVERY_INFLIGHT_RECONCILE_MS = 180_000L;
    public static final int RECOVERY_INFLIGHT_RECONCILE_LIMIT = 100;
    public static final long SYNC_REGISTRY_MS = 300_000L;

    public static final boolean CALLBACK_ENABLED = true;
    public static final long CALLBACK_TIMEOUT_MS = 5_000L;
    public static final int CALLBACK_MAX_ATTEMPTS = 3;

    // ── auth / api（基线偏开放；pro profile 收紧）────────────────────────────
    public static final boolean AUTH_ENABLED = false;
    public static final String AUTH_HEADER_NAME = "X-API-Key";
    public static final boolean AUTH_TASK_ISOLATION_ENABLED = false;
    public static final boolean AUTH_QUEUE_STATUS_REQUIRE_ADMIN = false;
    public static final boolean CONFIG_PROTECT_WRITES = false;
    public static final boolean API_EXPOSE_ERROR_DETAIL = false;
    public static final boolean BOOTSTRAP_ENABLED = true;
}
