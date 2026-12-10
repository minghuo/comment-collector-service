package com.sysj.collector.domain.service;

import com.sysj.collector.domain.dao.MasterTaskDao;
import com.sysj.collector.domain.document.MasterTask;
import com.sysj.collector.domain.document.TaskStatuses;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 用 Mongo 非终态子任务事实纠正 Redis 用户在途计数（RV-002），
 * 覆盖进程崩溃未释放、Redis 失败回退路径造成的漂移。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserInflightQuotaReconciler {

    @Value("${collector.recovery.inflight-reconcile-limit:100}")
    private int scanLimitDefault;

    private final MasterTaskDao masterTaskDao;
    private final UserInflightQuotaService userInflightQuotaService;
    private final SystemConfigService systemConfigService;

    private int scanLimit() {
        return (int) Math.max(1, systemConfigService.getLong(
                "collector.recovery.inflight-reconcile-limit", scanLimitDefault));
    }

    @Scheduled(fixedDelayString = "${collector.recovery.inflight-reconcile-ms:180000}",
            initialDelayString = "${collector.recovery.inflight-reconcile-initial-delay-ms:90000}")
    public void reconcile() {
        List<MasterTask> active = masterTaskDao.findByStatus(TaskStatuses.MASTER_ACTIVE);
        List<MasterTask> pending = masterTaskDao.findByStatus(TaskStatuses.MASTER_PENDING);
        Set<String> users = new HashSet<>();
        int limit = scanLimit();
        for (MasterTask m : active) {
            if (users.size() >= limit) {
                break;
            }
            if (m.getUserId() != null && !m.getUserId().isBlank()) {
                users.add(m.getUserId());
            }
        }
        for (MasterTask m : pending) {
            if (users.size() >= limit) {
                break;
            }
            if (m.getUserId() != null && !m.getUserId().isBlank()) {
                users.add(m.getUserId());
            }
        }
        if (users.isEmpty()) {
            return;
        }
        for (String userId : users) {
            userInflightQuotaService.reconcileUser(userId);
        }
        log.debug("用户在途配额对账完成: users={}", users.size());
    }
}
