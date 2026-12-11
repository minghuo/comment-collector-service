package com.sysj.collector.controller;

import com.sysj.collector.config.ApiKeyAuthenticator;
import com.sysj.collector.config.TaskOwnerBinder;
import com.sysj.collector.core.provider.support.UserInfoKeys;
import com.sysj.collector.domain.dao.MasterTaskDao;
import com.sysj.collector.domain.dao.UserInfoDao;
import com.sysj.collector.domain.document.MasterTask;
import com.sysj.collector.domain.document.UserInfoDoc;
import com.sysj.collector.domain.service.TaskManagementService;
import com.sysj.collector.facade.UserInfoFacade;
import com.sysj.collector.model.TaskCreateCommand;
import com.sysj.collector.model.TaskSubmitRequest;
import com.sysj.collector.model.UserInfoCollectRequest;
import com.sysj.collector.model.UserInfoCollectResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 用户信息接口（更新/刷新平台用户资料）。
 */
@Slf4j
@RestController
@RequestMapping("/api/user-info")
@RequiredArgsConstructor
@Tag(name = "用户信息接口", description = "按账号拉取/刷新用户资料；尚亿通用代理 TikHub")
public class UserInfoController {

    private final UserInfoFacade userInfoFacade;
    private final TaskManagementService taskManagementService;
    private final UserInfoDao userInfoDao;
    private final MasterTaskDao masterTaskDao;
    private final TaskOwnerBinder taskOwnerBinder;
    private final ApiKeyAuthenticator apiKeyAuthenticator;

    /** 任务归属校验开关，缺省关闭 = 保持内网直连的既有行为。 */
    @Value("${collector.auth.task-isolation-enabled:false}")
    private boolean taskIsolationEnabled;

    @PostMapping("/collect")
    @Operation(summary = "同步采集用户信息")
    public ResponseEntity<UserInfoCollectResult> collectSync(@RequestBody UserInfoCollectRequest request) {
        normalize(request);
        if (StringUtils.isBlank(request.resolveAccountId())) {
            return ResponseEntity.badRequest().body(UserInfoCollectResult.failed(
                    "accountId 与 fromUrl 至少提供一个"));
        }
        return ResponseEntity.ok(userInfoFacade.collectSync(request));
    }

    @PostMapping("/tasks")
    @Operation(summary = "异步创建用户信息采集任务")
    public ResponseEntity<?> createTask(@RequestBody TaskSubmitRequest request,
                                        HttpServletRequest httpRequest) {
        if (StringUtils.isBlank(request.getPlatform())) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false, "errorMessage", "platform 必填"));
        }
        List<String> links = request.getLinks();
        if (links == null || links.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false, "errorMessage", "links不能为空"));
        }
        String userId = taskOwnerBinder.bind(request.getUserId(), httpRequest);
        var masterTask = taskManagementService.createMasterTask(TaskCreateCommand.builder()
                .userId(userId)
                .userTierCode(request.getUserTierCode())
                .platformCode(request.getPlatform())
                .featureCode(UserInfoKeys.FEATURE_CODE)
                .links(links)
                .mode(StringUtils.defaultIfBlank(request.getMode(), "ASYNC"))
                .requestParams(request.getRequestParams())
                .supplierConstraint(request.getSupplierConstraint())
                .callbackUrl(request.getCallbackUrl())
                .idempotencyKey(request.getIdempotencyKey())
                .autoPage(request.getAutoPage())
                .build());
        Map<String, Object> response = new HashMap<>();
        response.put("success", true);
        response.put("taskId", masterTask.getId());
        response.put("platform", masterTask.getPlatformCode());
        response.put("feature", masterTask.getFeatureCode());
        response.put("totalLinks", masterTask.getTotalLinks());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/tasks/{taskId}/items")
    @Operation(summary = "分页查询任务下的用户信息")
    public ResponseEntity<Map<String, Object>> listItems(
            @PathVariable String taskId,
            @RequestParam(required = false) String userId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            HttpServletRequest request) {
        // 归属校验：与评论 comments / 账号历史 items 对齐；关闭时保持"不存在也返回空页"的既有行为
        if (taskIsolationEnabled) {
            MasterTask masterTask = masterTaskDao.findById(taskId).orElse(null);
            if (masterTask == null || !ownershipAllowed(masterTask, request)) {
                log.warn("用户信息结果查询被拒绝: taskId={} ip={}", taskId, request.getRemoteAddr());
                return ResponseEntity.notFound().build();
            }
        }

        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 1000);
        List<UserInfoDoc> items = userInfoDao.pageByTaskId(taskId, userId, safePage, safeSize);
        long total = userInfoDao.countByTaskId(taskId, userId);
        Map<String, Object> body = new HashMap<>();
        body.put("taskId", taskId);
        body.put("page", safePage);
        body.put("size", safeSize);
        body.put("total", total);
        body.put("items", items);
        return ResponseEntity.ok(body);
    }

    private static void normalize(UserInfoCollectRequest request) {
        if (StringUtils.isBlank(request.getFeatureCode())) {
            request.setFeatureCode(UserInfoKeys.FEATURE_CODE);
        }
    }

    /** 归属校验：开关关闭恒放行；无法识别身份或无归属方一律拒绝（fail closed），统一 404。 */
    private boolean ownershipAllowed(MasterTask task, HttpServletRequest request) {
        if (!taskIsolationEnabled) {
            return true;
        }
        String owner = apiKeyAuthenticator.ownerOf(request.getHeader(apiKeyAuthenticator.headerName()));
        String taskOwner = task.getUserId();
        if (StringUtils.isBlank(owner) || StringUtils.isBlank(taskOwner)) {
            return false;
        }
        return MessageDigest.isEqual(owner.getBytes(StandardCharsets.UTF_8),
                taskOwner.getBytes(StandardCharsets.UTF_8));
    }
}
