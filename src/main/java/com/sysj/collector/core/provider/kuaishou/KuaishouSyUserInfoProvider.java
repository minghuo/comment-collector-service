package com.sysj.collector.core.provider.kuaishou;

import com.sysj.collector.constants.SyTikHubPaths;
import com.sysj.collector.core.provider.Capability;
import com.sysj.collector.core.provider.ProviderCapability;
import com.sysj.collector.core.provider.ProviderMeta;
import com.sysj.collector.core.provider.UserInfoProvider;
import com.sysj.collector.core.provider.support.SyCommonClient;
import com.sysj.collector.core.provider.support.SyTikHubResponses;
import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.CommonStatusEnum;
import com.sysj.collector.model.UserInfo;
import com.sysj.collector.model.UserInfoCollectRequest;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 快手用户信息 - 尚亿通用代理（TikHub App {@code fetch_one_user_v2}）。
 */
@ProviderCapability({Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "kuaishou", feature = "user_info", name = "快手-尚亿用户信息",
        featureName = "快手用户信息", ratePerSecond = 1.0, maxRetry = 2, priority = 40)
@Slf4j
@Component("kuaishou_sy_user_info")
public class KuaishouSyUserInfoProvider implements UserInfoProvider {

    public static final String PROVIDER_KEY = "kuaishou_sy_user_info";

    private static final Pattern USER_ID = Pattern.compile("(?:userId=|/profile/)([A-Za-z0-9_-]+)");

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<UserInfo> fetchUserInfo(UserInfoCollectRequest request) {
        String userId = StringUtils.firstNonBlank(request.resolveAccountId(), extractUserId(request.getFromUrl()));
        if (StringUtils.isNotBlank(userId) && (userId.contains("/") || userId.contains("?"))) {
            userId = extractUserId(userId);
        }
        if (StringUtils.isBlank(userId)) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少快手 user_id");
        }
        Map<String, String> query = SyTikHubResponses.query();
        SyTikHubResponses.putIfPresent(query, "user_id", userId);
        log.info("[ks-sy-user] userId={}", userId);
        try {
            String body = SyCommonClient.get(SyTikHubPaths.KUAISHOU_USER_INFO, query);
            if (!SyTikHubResponses.isOk(body)) {
                return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR,
                        "上游失败: " + SyTikHubResponses.message(body));
            }
            UserInfo info = UserInfo.buildFromKuaishou(SyTikHubResponses.dataJson(body));
            if (info == null || StringUtils.isAllBlank(info.getUserId(), info.getUniqueId())) {
                return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, "用户信息解析为空");
            }
            return SyTikHubResponses.ok(List.of(info), false, null);
        } catch (Exception e) {
            log.warn("[ks-sy-user] failed: {}", e.getMessage());
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, e.getMessage());
        }
    }

    private static String extractUserId(String url) {
        if (StringUtils.isBlank(url)) {
            return null;
        }
        Matcher m = USER_ID.matcher(url);
        return m.find() ? m.group(1) : null;
    }
}
