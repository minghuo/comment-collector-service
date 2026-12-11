package com.sysj.collector.core.provider.douyin;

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
 * 抖音用户信息 - 尚亿通用代理（TikHub App V3 {@code handler_user_profile}）。
 */
@ProviderCapability({Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "douyin", feature = "user_info", name = "抖音-尚亿用户信息",
        featureName = "抖音用户信息", ratePerSecond = 1.0, maxRetry = 2, priority = 40)
@Slf4j
@Component("douyin_sy_user_info")
public class DouyinSyUserInfoProvider implements UserInfoProvider {

    public static final String PROVIDER_KEY = "douyin_sy_user_info";

    private static final Pattern SEC_UID = Pattern.compile("(?:sec_uid=|/user/)([A-Za-z0-9_-]{20,})");

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<UserInfo> fetchUserInfo(UserInfoCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String secUserId = StringUtils.firstNonBlank(
                extra.get(UserInfoKeys.SEC_USER_ID),
                extra.get("sec_user_id"),
                request.resolveAccountId(),
                extractSecUid(request.getFromUrl()));
        if (StringUtils.isNotBlank(secUserId) && (secUserId.contains("/") || secUserId.contains("?"))) {
            Matcher m = SEC_UID.matcher(secUserId);
            secUserId = m.find() ? m.group(1) : extractSecUid(secUserId);
        }
        if (StringUtils.isBlank(secUserId)) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少抖音 sec_user_id");
        }
        Map<String, String> query = SyTikHubResponses.query();
        SyTikHubResponses.putIfPresent(query, "sec_user_id", secUserId);
        log.info("[douyin-sy-user] secUserId={}", secUserId);
        try {
            String body = SyCommonClient.get(SyTikHubPaths.DOUYIN_USER_PROFILE, query);
            return mapUser(body, UserInfo::buildFromDouyin);
        } catch (Exception e) {
            log.warn("[douyin-sy-user] failed: {}", e.getMessage());
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, e.getMessage());
        }
    }

    static CommonEntity<UserInfo> mapUser(String body, java.util.function.Function<String, UserInfo> mapper) {
        if (!SyTikHubResponses.isOk(body)) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, "上游失败: " + SyTikHubResponses.message(body));
        }
        UserInfo info = mapper.apply(SyTikHubResponses.dataJson(body));
        if (info == null || StringUtils.isAllBlank(info.getUserId(), info.getSecUserId(), info.getUniqueId())) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, "用户信息解析为空");
        }
        return SyTikHubResponses.ok(List.of(info), false, null);
    }

    private static String extractSecUid(String url) {
        if (StringUtils.isBlank(url)) {
            return null;
        }
        Matcher m = SEC_UID.matcher(url);
        return m.find() ? m.group(1) : null;
    }
}
