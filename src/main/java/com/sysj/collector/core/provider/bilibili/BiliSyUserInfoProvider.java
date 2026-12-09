package com.sysj.collector.core.provider.bilibili;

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
 * B站用户信息 - 尚亿通用代理（TikHub App {@code fetch_user_info}）。
 */
@ProviderCapability({Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "bilibili", feature = "user_info", name = "B站-尚亿用户信息",
        featureName = "B站用户信息", ratePerSecond = 1.0, maxRetry = 2, priority = 40)
@Slf4j
@Component("bilibili_sy_user_info")
public class BiliSyUserInfoProvider implements UserInfoProvider {

    public static final String PROVIDER_KEY = "bilibili_sy_user_info";

    private static final Pattern SPACE = Pattern.compile("space\\.bilibili\\.com/(\\d+)");

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<UserInfo> fetchUserInfo(UserInfoCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String userId = StringUtils.firstNonBlank(
                extra.get("userId"), extra.get("mid"),
                request.resolveAccountId(), extractMid(request.getFromUrl()));
        if (StringUtils.isNotBlank(userId) && !userId.matches("\\d+")) {
            userId = extractMid(userId);
        }
        if (StringUtils.isBlank(userId) || !userId.matches("\\d+")) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少 B站 user_id / mid");
        }
        Map<String, String> query = SyTikHubResponses.query();
        SyTikHubResponses.putIfPresent(query, "user_id", userId);
        log.info("[bili-sy-user] userId={}", userId);
        try {
            String body = SyCommonClient.get(SyTikHubPaths.BILI_USER_INFO, query);
            if (!SyTikHubResponses.isOk(body)) {
                return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR,
                        "上游失败: " + SyTikHubResponses.message(body));
            }
            UserInfo info = UserInfo.buildFromBilibili(SyTikHubResponses.dataJson(body));
            if (info == null || StringUtils.isBlank(info.getUserId())) {
                return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, "用户信息解析为空");
            }
            return SyTikHubResponses.ok(List.of(info), false, null);
        } catch (Exception e) {
            log.warn("[bili-sy-user] failed: {}", e.getMessage());
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, e.getMessage());
        }
    }

    private static String extractMid(String url) {
        if (StringUtils.isBlank(url)) {
            return null;
        }
        Matcher m = SPACE.matcher(url);
        return m.find() ? m.group(1) : null;
    }
}
