package com.sysj.collector.controller;

import com.sysj.collector.config.TaskOwnerBinder;
import com.sysj.collector.core.provider.support.UserInfoKeys;
import com.sysj.collector.domain.dao.UserInfoDao;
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
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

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
    private final TaskOwnerBinder taskOwnerBinder;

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
            @RequestParam(defaultValue = "20") int size) {
        List<UserInfoDoc> items = userInfoDao.pageByTaskId(taskId, userId, page, size);
        long total = userInfoDao.countByTaskId(taskId, userId);
        Map<String, Object> body = new HashMap<>();
        body.put("taskId", taskId);
        body.put("page", page);
        body.put("size", size);
        body.put("total", total);
        body.put("items", items);
        return ResponseEntity.ok(body);
    }

    private static void normalize(UserInfoCollectRequest request) {
        if (StringUtils.isBlank(request.getFeatureCode())) {
            request.setFeatureCode(UserInfoKeys.FEATURE_CODE);
        }
    }
}
