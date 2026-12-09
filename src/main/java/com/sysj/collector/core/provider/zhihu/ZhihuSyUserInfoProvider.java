package com.sysj.collector.core.provider.zhihu;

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
 * 知乎用户信息 - 尚亿通用代理（TikHub Web {@code fetch_user_info}）。
 */
@ProviderCapability({Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "zhihu", feature = "user_info", name = "知乎-尚亿用户信息",
        featureName = "知乎用户信息", ratePerSecond = 1.0, maxRetry = 2, priority = 40)
@Slf4j
@Component("zhihu_sy_user_info")
public class ZhihuSyUserInfoProvider implements UserInfoProvider {

    public static final String PROVIDER_KEY = "zhihu_sy_user_info";

    private static final Pattern TOKEN = Pattern.compile("zhihu\\.com/people/([A-Za-z0-9_-]+)");

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<UserInfo> fetchUserInfo(UserInfoCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String token = StringUtils.firstNonBlank(
                extra.get(UserInfoKeys.USER_URL_TOKEN),
                extra.get("userUrlToken"),
                extra.get("url_token"),
                request.resolveAccountId(),
                extractToken(request.getFromUrl()));
        if (StringUtils.isNotBlank(token) && (token.contains("/") || token.contains("?"))) {
            token = extractToken(token);
        }
        if (StringUtils.isBlank(token)) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少知乎 user_url_token");
        }
        Map<String, String> query = SyTikHubResponses.query();
        SyTikHubResponses.putIfPresent(query, "user_url_token", token);
        log.info("[zhihu-sy-user] token={}", token);
        try {
            String body = SyCommonClient.get(SyTikHubPaths.ZHIHU_USER_INFO, query);
            if (!SyTikHubResponses.isOk(body)) {
                return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR,
                        "上游失败: " + SyTikHubResponses.message(body));
            }
            UserInfo info = UserInfo.buildFromZhihu(SyTikHubResponses.dataJson(body));
            if (info == null || StringUtils.isAllBlank(info.getUserId(), info.getUniqueId())) {
                return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, "用户信息解析为空");
            }
            return SyTikHubResponses.ok(List.of(info), false, null);
        } catch (Exception e) {
            log.warn("[zhihu-sy-user] failed: {}", e.getMessage());
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, e.getMessage());
        }
    }

    private static String extractToken(String url) {
        if (StringUtils.isBlank(url)) {
            return null;
        }
        Matcher m = TOKEN.matcher(url);
        return m.find() ? m.group(1) : null;
    }
}
