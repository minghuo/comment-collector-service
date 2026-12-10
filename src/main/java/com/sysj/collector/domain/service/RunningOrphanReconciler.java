package com.sysj.collector.domain.service;

import com.sysj.collector.domain.dao.MasterTaskDao;
import com.sysj.collector.domain.dao.SubTaskDao;
import com.sysj.collector.domain.document.MasterTask;
import com.sysj.collector.domain.document.SubTask;
import com.sysj.collector.domain.document.TaskStatuses;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * 陈旧 RUNNING 子任务对账：CAS 入队间隙崩溃或异常补偿遗漏时留下的墓碑，
 * 以及 {@code leaseExpireAt} 已过期的无主执行，重新交回投递路径。
 *
 * <p>执行中的任务由消费者续租（lease + updateTime），不会落入本扫描窗口；
 * 他实例 stealLease 后旧执行的终态写入会因 fencing 失败而丢弃（RV-004）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RunningOrphanReconciler {

    @Value("${collector.recovery.stale-running-ms:600000}")
    private long staleRunningMsDefault;

    @Value("${collector.recovery.orphan-scan-limit:100}")
    private int scanLimitDefault;

    private final SubTaskDao subTaskDao;
    private final MasterTaskDao masterTaskDao;
    private final TaskManagementService taskManagementService;
    private final SystemConfigService systemConfigService;

    private long staleRunningMs() {
        return Math.max(10_000L, systemConfigService.getLong(
                "collector.recovery.stale-running-ms", staleRunningMsDefault));
    }

    private int scanLimit() {
        return (int) Math.max(1, systemConfigService.getLong(
                "collector.recovery.orphan-scan-limit", scanLimitDefault));
    }

    @Scheduled(fixedDelayString = "${collector.recovery.orphan-scan-ms:60000}",
            initialDelayString = "${collector.recovery.orphan-initial-delay-ms:45000}")
    public void reconcileStaleRunning() {
        Instant staleBefore = Instant.now().minusMillis(staleRunningMs());
        List<SubTask> stale = subTaskDao.findStaleRunning(staleBefore, scanLimit());
        if (stale.isEmpty()) {
            return;
        }
        log.info("陈旧 RUNNING 对账: 候选{}个 staleBefore={}", stale.size(), staleBefore);
        int recovered = 0;
        for (SubTask subTask : stale) {
            MasterTask master = masterTaskDao.findById(subTask.getMasterTaskId()).orElse(null);
            if (master == null) {
                log.warn("对账跳过：主任务不存在，子任务判死: subTaskId={} masterTaskId={}",
                        subTask.getId(), subTask.getMasterTaskId());
                subTaskDao.markTerminalIfFirst(subTask.getId(), TaskStatuses.SUB_FAILED,
                        null, null, "主任务不存在，对账判死");
                continue;
            }
            if (!TaskStatuses.MASTER_ACTIVE.equals(master.getStatus())
                    && !TaskStatuses.MASTER_PENDING.equals(master.getStatus())) {
                log.debug("对账跳过：主任务已终态: masterTaskId={} status={}",
                        master.getId(), master.getStatus());
                continue;
            }
            // 交回投递：内部 markRunningIfStale 抢占成功才会真正入队
            subTask.setStatus(TaskStatuses.SUB_PENDING);
            taskManagementService.submitSubTask(master, subTask);
            recovered++;
        }
        log.info("陈旧 RUNNING 对账完成: 已尝试重投{}个", recovered);
    }
}
