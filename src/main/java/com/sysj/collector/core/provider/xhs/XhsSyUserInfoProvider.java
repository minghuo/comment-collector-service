package com.sysj.collector.core.provider.xhs;

import com.sysj.collector.constants.SyTikHubPaths;
import com.sysj.collector.core.provider.Capability;
import com.sysj.collector.core.provider.ProviderCapability;
import com.sysj.collector.core.provider.ProviderMeta;
import com.sysj.collector.core.provider.UserInfoProvider;
import com.sysj.collector.core.provider.support.SyCommonClient;
import com.sysj.collector.core.provider.support.SyTikHubResponses;
import com.sysj.collector.core.provider.support.UserInfoKeys;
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
 * 小红书用户信息 - 尚亿通用代理（TikHub App V2 {@code get_user_info}）。
 */
@ProviderCapability({Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "xhs", feature = "user_info", name = "小红书-尚亿用户信息",
        featureName = "小红书用户信息", ratePerSecond = 1.0, maxRetry = 2, priority = 40)
@Slf4j
@Component("xhs_sy_user_info")
public class XhsSyUserInfoProvider implements UserInfoProvider {

    public static final String PROVIDER_KEY = "xhs_sy_user_info";

    private static final Pattern USER_ID = Pattern.compile("/user/profile/([0-9a-fA-F]{24})");

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<UserInfo> fetchUserInfo(UserInfoCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String userId = StringUtils.firstNonBlank(
                extra.get(UserInfoKeys.ACCOUNT_ID),
                request.resolveAccountId(),
                extractUserId(request.getFromUrl()));
        String shareText = StringUtils.firstNonBlank(extra.get("shareText"), request.getFromUrl());
        if (StringUtils.isNotBlank(userId) && (userId.contains("/") || userId.contains("?"))) {
            userId = extractUserId(userId);
        }
        if (StringUtils.isBlank(userId) && StringUtils.isBlank(shareText)) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少小红书 user_id / share_text");
        }
        Map<String, String> query = SyTikHubResponses.query();
        SyTikHubResponses.putIfPresent(query, "user_id", userId);
        SyTikHubResponses.putIfPresent(query, "share_text", shareText);
        log.info("[xhs-sy-user] userId={}", userId);
        try {
            String body = SyCommonClient.get(SyTikHubPaths.XHS_USER_INFO, query);
            if (!SyTikHubResponses.isOk(body)) {
                return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR,
                        "上游失败: " + SyTikHubResponses.message(body));
            }
            UserInfo info = UserInfo.buildFromXhs(SyTikHubResponses.dataJson(body));
            if (info == null || StringUtils.isBlank(info.getUserId())) {
                return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, "用户信息解析为空");
            }
            return SyTikHubResponses.ok(List.of(info), false, null);
        } catch (Exception e) {
            log.warn("[xhs-sy-user] failed: {}", e.getMessage());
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
