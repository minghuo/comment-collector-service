package com.sysj.collector.domain.service;

import com.sysj.collector.domain.dao.MasterTaskDao;
import com.sysj.collector.domain.dao.SubTaskDao;
import com.sysj.collector.domain.document.MasterTask;
import com.sysj.collector.domain.document.TaskStatuses;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * 按子任务事实重算 ACTIVE 主任务的 {@code totalLinks}，修复续采中途崩溃导致的计数漂移。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TotalLinksReconciler {

    @Value("${collector.recovery.total-links-reconcile-limit:50}")
    private int scanLimitDefault;

    /**
     * 跳过近期有写入的主任务，避免与续采「先插子任务再 incTotalLinks」窗口竞态：
     * 对账先把 totalLinks 抬到含新子任务，随后业务再 +1 造成虚高。
     */
    @Value("${collector.recovery.total-links-reconcile-stale-ms:120000}")
    private long reconcileStaleMsDefault;

    private final MasterTaskDao masterTaskDao;
    private final SubTaskDao subTaskDao;
    private final MongoTemplate mongoTemplate;
    private final SystemConfigService systemConfigService;

    private int scanLimit() {
        return (int) Math.max(1, systemConfigService.getLong(
                "collector.recovery.total-links-reconcile-limit", scanLimitDefault));
    }

    @Scheduled(fixedDelayString = "${collector.recovery.total-links-reconcile-ms:300000}",
            initialDelayString = "${collector.recovery.total-links-reconcile-initial-delay-ms:120000}")
    public void reconcile() {
        List<MasterTask> active = masterTaskDao.findByStatus(TaskStatuses.MASTER_ACTIVE);
        if (active.isEmpty()) {
            return;
        }
        int limit = scanLimit();
        long staleMs = Math.max(30_000L, systemConfigService.getLong(
                "collector.recovery.total-links-reconcile-stale-ms", reconcileStaleMsDefault));
        Instant staleBefore = Instant.now().minusMillis(staleMs);
        int checked = 0;
        int fixed = 0;
        for (MasterTask master : active) {
            if (checked >= limit) {
                break;
            }
            checked++;
            Instant updated = master.getUpdateTime();
            if (updated != null && updated.isAfter(staleBefore)) {
                continue;
            }
            long actual = subTaskDao.countByMasterTaskId(master.getId());
            int recorded = master.getTotalLinks();
            if (actual == recorded) {
                continue;
            }
            // 用 $max 抬升或仅在 recorded 更大时 CAS 下调，避免与续采 raiseTotalLinksTo 交错虚高
            if (actual > recorded) {
                var raised = masterTaskDao.raiseTotalLinksTo(master.getId(), (int) actual);
                if (raised.isPresent() && raised.get().getTotalLinks() == (int) actual) {
                    fixed++;
                    log.warn("主任务 totalLinks 对账抬升: taskId={} {} → {}",
                            master.getId(), recorded, actual);
                }
            } else {
                Query query = new Query(Criteria.where("id").is(master.getId())
                        .and("status").is(TaskStatuses.MASTER_ACTIVE)
                        .and("totalLinks").is(recorded));
                Update update = new Update()
                        .set("totalLinks", (int) actual)
                        .set("updateTime", Instant.now());
                var result = mongoTemplate.updateFirst(query, update, MasterTask.class);
                if (result.getModifiedCount() == 1) {
                    fixed++;
                    log.warn("主任务 totalLinks 对账下调: taskId={} {} → {}",
                            master.getId(), recorded, actual);
                }
            }
        }
        if (fixed > 0) {
            log.info("totalLinks 对账完成: checked={} fixed={}", checked, fixed);
        }
    }
}
