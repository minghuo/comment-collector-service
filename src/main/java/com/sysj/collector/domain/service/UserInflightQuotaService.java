package com.sysj.collector.domain.service;

import com.sysj.collector.domain.dao.MasterTaskDao;
import com.sysj.collector.domain.dao.SubTaskDao;
import com.sysj.collector.domain.document.MasterTask;
import com.sysj.collector.domain.document.TaskStatuses;
import com.sysj.collector.exception.QueueFullException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 单用户在途子任务配额（RV-002）：Redis Lua 原子预留/释放，避免 check-then-act 超卖。
 *
 * <p>Redis 不可用时：{@code fail-closed=true}（pro 默认）直接拒绝；否则回退 Mongo 快照软限制。
 * 周期对账默认<strong>只升不降</strong>，避免覆盖并发预留；用户无开放主任务时强制纠偏。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserInflightQuotaService {

    private static final String KEY_PREFIX = "collector:inflight:";

    private static final DefaultRedisScript<Long> RESERVE_SCRIPT = new DefaultRedisScript<>("""
            local cur = tonumber(redis.call('GET', KEYS[1]) or '0')
            local need = tonumber(ARGV[1])
            local limit = tonumber(ARGV[2])
            local ttl = tonumber(ARGV[3])
            if cur + need > limit then
              return -1
            end
            local after = redis.call('INCRBY', KEYS[1], need)
            if ttl and ttl > 0 then
              redis.call('EXPIRE', KEYS[1], ttl)
            end
            return after
            """, Long.class);

    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>("""
            local cur = tonumber(redis.call('GET', KEYS[1]) or '0')
            local delta = tonumber(ARGV[1])
            if delta <= 0 then
              return cur
            end
            local next = cur - delta
            if next <= 0 then
              redis.call('DEL', KEYS[1])
              return 0
            end
            redis.call('SET', KEYS[1], next)
            return next
            """, Long.class);

    /**
     * ARGV[1]=mongoActual ARGV[2]=force(0/1) ARGV[3]=ttl
     * force=0：只升不降（actual &gt; cur 才 SET），避免覆盖并发 INCRBY；
     * force=1：强制写成 actual（用户无开放主任务时清漂移）。
     */
    private static final DefaultRedisScript<Long> RECONCILE_SCRIPT = new DefaultRedisScript<>("""
            local actual = tonumber(ARGV[1])
            local force = tonumber(ARGV[2])
            local ttl = tonumber(ARGV[3])
            local curRaw = redis.call('GET', KEYS[1])
            local cur = tonumber(curRaw or '-1')
            if force == 1 then
              if actual <= 0 then
                redis.call('DEL', KEYS[1])
                return 0
              end
              redis.call('SET', KEYS[1], actual)
              if ttl and ttl > 0 then
                redis.call('EXPIRE', KEYS[1], ttl)
              end
              return actual
            end
            if cur < 0 then
              if actual > 0 then
                redis.call('SET', KEYS[1], actual)
                if ttl and ttl > 0 then
                  redis.call('EXPIRE', KEYS[1], ttl)
                end
                return actual
              end
              return 0
            end
            if actual > cur then
              redis.call('SET', KEYS[1], actual)
              if ttl and ttl > 0 then
                redis.call('EXPIRE', KEYS[1], ttl)
              end
              return actual
            end
            return cur
            """, Long.class);

    @Value("${collector.task.per-user-inflight-key-ttl-seconds:604800}")
    private long keyTtlSecondsDefault;

    @Value("${collector.task.per-user-inflight-limit:0}")
    private int limitDefault;

    /** Redis 不可用时是否硬拒绝（true）还是 Mongo 快照软限制（false）。 */
    @Value("${collector.task.per-user-inflight-fail-closed:false}")
    private boolean failClosedDefault;

    private final StringRedisTemplate redisTemplate;
    private final SystemConfigService systemConfigService;
    private final MasterTaskDao masterTaskDao;
    private final SubTaskDao subTaskDao;
    private final com.sysj.collector.facade.RedisHealthMonitor redisHealth;

    private int limit() {
        return (int) systemConfigService.getLong(
                "collector.task.per-user-inflight-limit", limitDefault);
    }

    private boolean failClosed() {
        return systemConfigService.getBool(
                "collector.task.per-user-inflight-fail-closed", failClosedDefault);
    }

    private long keyTtl() {
        return Math.max(3600L, systemConfigService.getLong(
                "collector.task.per-user-inflight-key-ttl-seconds", keyTtlSecondsDefault));
    }

    private static String keyOf(String userId) {
        return KEY_PREFIX + userId;
    }

    /**
     * 原子预留 {@code slots} 个在途名额。
     *
     * @throws QueueFullException 超限或（fail-closed 下）Redis 不可用
     */
    public void reserve(String userId, int slots) {
        int need = Math.max(1, slots);
        int lim = limit();
        if (lim <= 0 || userId == null || userId.isBlank()) {
            return;
        }
        if (redisHealth.isAvailable()) {
            try {
                Long after = redisTemplate.execute(RESERVE_SCRIPT, List.of(keyOf(userId)),
                        String.valueOf(need), String.valueOf(lim), String.valueOf(keyTtl()));
                if (after != null && after >= 0) {
                    return;
                }
                if (after != null && after == -1L) {
                    long cur = currentRedis(userId);
                    throw new QueueFullException((int) cur, lim, (int) Math.max(0, lim - cur));
                }
            } catch (QueueFullException e) {
                throw e;
            } catch (Exception e) {
                redisHealth.markFailure("inflightReserve", e);
                log.warn("用户在途配额 Redis 预留失败: userId={} failClosed={} error={}",
                        userId, failClosed(), e.getMessage());
                if (failClosed()) {
                    throw new QueueFullException(0, lim, 0);
                }
            }
        } else if (failClosed()) {
            log.warn("用户在途配额 fail-closed：Redis 不可用，拒绝预留 userId={}", userId);
            throw new QueueFullException(0, lim, 0);
        }
        enforceMongoSnapshot(userId, need, lim);
    }

    /** 归还预留（创建失败/去重未用完/子任务终态）。 */
    public void release(String userId, int slots) {
        int delta = Math.max(0, slots);
        if (delta == 0 || userId == null || userId.isBlank() || limit() <= 0) {
            return;
        }
        if (!redisHealth.isAvailable()) {
            return;
        }
        try {
            redisTemplate.execute(RELEASE_SCRIPT, List.of(keyOf(userId)), String.valueOf(delta));
        } catch (Exception e) {
            redisHealth.markFailure("inflightRelease", e);
            log.warn("用户在途配额 Redis 释放失败(忽略，待对账): userId={} delta={} error={}",
                    userId, delta, e.getMessage());
        }
    }

    /**
     * 用 Mongo 非终态子任务数纠偏 Redis。
     *
     * <p>默认只升不降，避免对账 SET 覆盖并发预留；当用户无 ACTIVE/PENDING 主任务时强制对齐。
     */
    public void reconcileUser(String userId) {
        if (userId == null || userId.isBlank() || limit() <= 0 || !redisHealth.isAvailable()) {
            return;
        }
        List<MasterTask> openMasters = masterTaskDao.findByUserIdAndStatusIn(
                userId, List.of(TaskStatuses.MASTER_ACTIVE, TaskStatuses.MASTER_PENDING));
        boolean force = openMasters.isEmpty();
        long actual = force ? 0L : subTaskDao.countByMasterTaskIdsAndStatusIn(
                openMasters.stream().map(MasterTask::getId).toList(), TaskStatuses.SUB_NON_TERMINAL);
        try {
            redisTemplate.execute(RECONCILE_SCRIPT, List.of(keyOf(userId)),
                    String.valueOf(actual), force ? "1" : "0", String.valueOf(keyTtl()));
        } catch (Exception e) {
            redisHealth.markFailure("inflightReconcile", e);
        }
    }

    private void enforceMongoSnapshot(String userId, int need, int lim) {
        long inflight = mongoInflight(userId);
        if (inflight + need > lim) {
            throw new QueueFullException((int) inflight, lim,
                    (int) Math.max(0, lim - inflight));
        }
    }

    private long mongoInflight(String userId) {
        List<MasterTask> openMasters = masterTaskDao.findByUserIdAndStatusIn(
                userId, List.of(TaskStatuses.MASTER_ACTIVE, TaskStatuses.MASTER_PENDING));
        List<String> masterIds = openMasters.stream().map(MasterTask::getId).toList();
        return subTaskDao.countByMasterTaskIdsAndStatusIn(masterIds, TaskStatuses.SUB_NON_TERMINAL);
    }

    private long currentRedis(String userId) {
        try {
            String raw = redisTemplate.opsForValue().get(keyOf(userId));
            return raw == null ? 0L : Long.parseLong(raw);
        } catch (Exception e) {
            return 0L;
        }
    }
}
