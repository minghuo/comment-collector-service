package com.sysj.collector.facade;

import com.sysj.collector.core.pipeline.ProviderInvocationPipeline;
import com.sysj.collector.core.provider.Capability;
import com.sysj.collector.core.provider.UserInfoProvider;
import com.sysj.collector.core.router.DynamicProviderRouter;
import com.sysj.collector.domain.dao.UserInfoDao;
import com.sysj.collector.domain.document.PlatformFeatureConfig;
import com.sysj.collector.domain.document.PlatformFeatureConfig.ProviderConfig;
import com.sysj.collector.domain.document.UserInfoDoc;
import com.sysj.collector.domain.document.UserTierConfig.FeatureProviderConfig;
import com.sysj.collector.domain.service.ProviderConfigService;
import com.sysj.collector.exception.ProviderInvocationException;
import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.UserInfo;
import com.sysj.collector.model.UserInfoCollectRequest;
import com.sysj.collector.model.UserInfoCollectResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 用户信息采集门面：配置 → 路由 → 管线 → 落库，与 {@link AccountHistoryFacade} 同构。
 */
@Slf4j
@Service
public class UserInfoFacade {

    private final ProviderConfigService configService;
    private final DynamicProviderRouter router;
    private final ProviderInvocationPipeline pipeline;
    private final ApplicationContext applicationContext;
    private final UserInfoDao userInfoDao;
    private final CollectAttemptBudget attemptBudget;

    public UserInfoFacade(ProviderConfigService configService,
                          DynamicProviderRouter router,
                          ProviderInvocationPipeline pipeline,
                          ApplicationContext applicationContext,
                          UserInfoDao userInfoDao,
                          CollectAttemptBudget attemptBudget) {
        this.configService = configService;
        this.router = router;
        this.pipeline = pipeline;
        this.applicationContext = applicationContext;
        this.userInfoDao = userInfoDao;
        this.attemptBudget = attemptBudget;
    }

    public UserInfoCollectResult collectSync(UserInfoCollectRequest request) {
        return doCollect(request);
    }

    public UserInfoCollectResult doCollect(UserInfoCollectRequest request) {
        String platform = request.getPlatformCode();
        String feature = request.getFeatureCode();

        PlatformFeatureConfig featureConfig = configService.loadFeatureConfig(platform, feature);
        List<ProviderConfig> allProviders = featureConfig.getProviders();
        if (allProviders == null || allProviders.isEmpty()) {
            return UserInfoCollectResult.failed("该功能未配置供应商");
        }

        if (request.getSpecifiedProviderKey() != null) {
            List<ProviderConfig> specified = router.select(DynamicProviderRouter.RouteContext.specified(
                    platform, feature, allProviders, request.getSpecifiedProviderKey()));
            if (specified.isEmpty()) {
                return UserInfoCollectResult.failed(
                        "指定的供应商不可用: " + request.getSpecifiedProviderKey());
            }
            return executeProviderRetry(request, specified.get(0));
        }

        FeatureProviderConfig featurePreference = configService
                .resolveFeaturePreference(request.getUserTierCode(), platform, feature)
                .orElse(null);

        router.incrementPending(platform, feature);
        try {
            DynamicProviderRouter.RouteResult routeResult = router.selectDetailed(
                    DynamicProviderRouter.RouteContext.of(platform, feature, allProviders,
                            featurePreference,
                            Capability.parse(request.getRequiredCapabilities()),
                            Capability.parse(request.getExcludedCapabilities())));

            List<ProviderConfig> candidates = routeResult.candidates();
            if (candidates.isEmpty()) {
                return UserInfoCollectResult.failed(routeResult.reason());
            }

            Set<String> excludedKeys = new HashSet<>();
            Map<String, String> providerErrors = new LinkedHashMap<>();
            long deadlineAt = attemptBudget.deadlineAtMs();
            int maxAttempts = attemptBudget.maxAttempts();
            AtomicInteger attemptsUsed = attemptBudget.newCounter();
            for (ProviderConfig providerConfig : candidates) {
                String key = providerConfig.getProviderKey();
                if (excludedKeys.contains(key)) {
                    continue;
                }
                if (attemptBudget.deadlineExceeded(deadlineAt)) {
                    providerErrors.put("_deadline", "整次采集墙钟预算耗尽");
                    break;
                }
                var circuit = router.circuitStateOf(platform, feature, key);
                if (circuit == com.sysj.collector.core.circuit.CircuitState.OPEN) {
                    providerErrors.put(key, "熔断中(OPEN)，跳过");
                    excludedKeys.add(key);
                    continue;
                }
                if (attemptBudget.attemptsExhausted(attemptsUsed, maxAttempts)) {
                    providerErrors.put("_budget", "跨候选供应商调用次数耗尽（已用 "
                            + attemptsUsed.get() + "/" + maxAttempts + "）");
                    break;
                }
                UserInfoCollectResult result = executeProviderWithSwitch(
                        request, providerConfig, excludedKeys, providerErrors,
                        attemptsUsed, maxAttempts, deadlineAt);
                if (result != null && result.isSuccess()) {
                    return result;
                }
                excludedKeys.add(key);
            }
            return UserInfoCollectResult.failed("所有供应商均不可用: " + providerErrors);
        } finally {
            router.decrementPending(platform, feature);
        }
    }

    private UserInfoCollectResult executeProviderWithSwitch(
            UserInfoCollectRequest request,
            ProviderConfig providerConfig,
            Set<String> excludedKeys,
            Map<String, String> providerErrors,
            AtomicInteger attemptsUsed,
            int maxAttempts,
            long deadlineAtMs) {

        String key = providerConfig.getProviderKey();
        UserInfoProvider provider;
        try {
            provider = applicationContext.getBean(key, UserInfoProvider.class);
        } catch (Exception e) {
            log.error("用户信息供应商 Bean 未找到: providerKey={}", key);
            providerErrors.put(key, "Bean 未注册");
            excludedKeys.add(key);
            return null;
        }

        try {
            CommonEntity<UserInfo> entity = pipeline.invoke(
                    request, providerConfig, () -> provider.fetchUserInfo(request),
                    attemptsUsed, maxAttempts, deadlineAtMs);
            return toResult(request, key, entity);
        } catch (Exception e) {
            log.error("用户信息供应商执行失败，切换: provider={} error={}", key, e.getMessage());
            providerErrors.put(key, e.getMessage());
            excludedKeys.add(key);
            return null;
        }
    }

    private UserInfoCollectResult executeProviderRetry(
            UserInfoCollectRequest request, ProviderConfig providerConfig) {
        String key = providerConfig.getProviderKey();
        UserInfoProvider provider;
        try {
            provider = applicationContext.getBean(key, UserInfoProvider.class);
        } catch (Exception e) {
            return UserInfoCollectResult.failed("供应商 Bean 未注册: " + key);
        }
        try {
            CommonEntity<UserInfo> entity = pipeline.invoke(
                    request, providerConfig, () -> provider.fetchUserInfo(request),
                    attemptBudget.newCounter(), attemptBudget.maxAttempts(), attemptBudget.deadlineAtMs());
            return toResult(request, key, entity);
        } catch (ProviderInvocationException e) {
            throw e;
        } catch (Exception e) {
            throw new ProviderInvocationException(key, "供应商 [" + key + "] 执行失败: " + e.getMessage(), e);
        }
    }

    private UserInfoCollectResult toResult(UserInfoCollectRequest request,
                                           String providerKey,
                                           CommonEntity<UserInfo> entity) {
        List<UserInfo> items = entity.getDataList() == null
                ? Collections.emptyList() : entity.getDataList();
        persist(request, providerKey, items);
        return UserInfoCollectResult.builder()
                .success(true)
                .providerUsed(providerKey)
                .taskId(request.getTaskId())
                .items(items)
                .build();
    }

    private int persist(UserInfoCollectRequest request, String providerKey, List<UserInfo> items) {
        String taskId = request.getTaskId();
        if (taskId == null || taskId.isBlank() || items.isEmpty()) {
            return 0;
        }
        List<UserInfoDoc> docs = new ArrayList<>(items.size());
        for (UserInfo item : items) {
            // 抖音等平台可能只有 secUserId；有任一稳定标识即可落库
            if (org.apache.commons.lang3.StringUtils.isAllBlank(
                    item.getUserId(), item.getSecUserId(), item.getUniqueId())) {
                continue;
            }
            docs.add(UserInfoDoc.from(request.getPlatformCode(), providerKey,
                    taskId, request.getSubTaskId(), request.getFromUrl(), item));
        }
        if (docs.isEmpty()) {
            return 0;
        }
        try {
            int saved = userInfoDao.saveAll(docs);
            log.info("用户信息已落库: taskId={} platform={} provider={} saved={}/{}",
                    taskId, request.getPlatformCode(), providerKey, saved, items.size());
            return saved;
        } catch (Exception e) {
            log.error("用户信息落库失败（不影响本次返回）: taskId={} error={}", taskId, e.getMessage(), e);
            return 0;
        }
    }
}
