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
 * <p>Redis 不可用时回退到 Mongo 快照计数（软限制）。周期对账用 Mongo 事实纠正漂移。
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

    /** Redis 计数 key TTL（秒）；配合周期对账防永久漂移。 */
    @Value("${collector.task.per-user-inflight-key-ttl-seconds:604800}")
    private long keyTtlSecondsDefault;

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

    @Value("${collector.task.per-user-inflight-limit:0}")
    private int limitDefault;

    private final StringRedisTemplate redisTemplate;
    private final SystemConfigService systemConfigService;
    private final MasterTaskDao masterTaskDao;
    private final SubTaskDao subTaskDao;
    private final com.sysj.collector.facade.RedisHealthMonitor redisHealth;

    private int limit() {
        return (int) systemConfigService.getLong(
                "collector.task.per-user-inflight-limit", limitDefault);
    }

    private static String keyOf(String userId) {
        return KEY_PREFIX + userId;
    }

    /**
     * 原子预留 {@code slots} 个在途名额。
     *
     * @throws QueueFullException 超限
     */
    public void reserve(String userId, int slots) {
        int need = Math.max(1, slots);
        int lim = limit();
        if (lim <= 0 || userId == null || userId.isBlank()) {
            return;
        }
        if (redisHealth.isAvailable()) {
            try {
                long ttl = Math.max(3600L, systemConfigService.getLong(
                        "collector.task.per-user-inflight-key-ttl-seconds", keyTtlSecondsDefault));
                Long after = redisTemplate.execute(RESERVE_SCRIPT, List.of(keyOf(userId)),
                        String.valueOf(need), String.valueOf(lim), String.valueOf(ttl));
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
                log.warn("用户在途配额 Redis 预留失败，回退 Mongo 快照: userId={} error={}",
                        userId, e.getMessage());
            }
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

    /** 用 Mongo 非终态子任务数覆盖 Redis 计数（纠偏）。 */
    public void reconcileUser(String userId) {
        if (userId == null || userId.isBlank() || limit() <= 0 || !redisHealth.isAvailable()) {
            return;
        }
        long actual = mongoInflight(userId);
        try {
            if (actual <= 0) {
                redisTemplate.delete(keyOf(userId));
            } else {
                redisTemplate.opsForValue().set(keyOf(userId), String.valueOf(actual));
            }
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
