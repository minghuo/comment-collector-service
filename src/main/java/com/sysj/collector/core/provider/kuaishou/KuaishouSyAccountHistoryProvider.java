package com.sysj.collector.core.provider.kuaishou;

import com.sysj.collector.constants.SyTikHubPaths;
import com.sysj.collector.core.provider.AccountHistoryProvider;
import com.sysj.collector.core.provider.Capability;
import com.sysj.collector.core.provider.ProviderCapability;
import com.sysj.collector.core.provider.ProviderMeta;
import com.sysj.collector.core.provider.support.SyCommonClient;
import com.sysj.collector.core.provider.support.SyTikHubResponses;
import com.sysj.collector.model.AccountHistoryCollectRequest;
import com.sysj.collector.model.AccountHistoryItem;
import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.CommonStatusEnum;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 快手账号历史 - 尚亿通用代理（TikHub App {@code fetch_user_post_v2}）。
 */
@ProviderCapability({Capability.CURSOR_PAGING, Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "kuaishou", feature = "account_history", name = "快手-尚亿账号历史",
        featureName = "快手账号历史", ratePerSecond = 1.0, maxRetry = 2, priority = 40)
@Slf4j
@Component("kuaishou_sy_account_history")
public class KuaishouSyAccountHistoryProvider implements AccountHistoryProvider {

    public static final String PROVIDER_KEY = "kuaishou_sy_account_history";

    private static final Pattern USER_ID = Pattern.compile("(?:userId=|/profile/)(\\d+)");

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<AccountHistoryItem> fetchHistory(AccountHistoryCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String userId = StringUtils.firstNonBlank(request.resolveAccountId(), extractUserId(request.getFromUrl()));
        if (StringUtils.isNotBlank(userId) && !userId.matches("\\d+")) {
            userId = extractUserId(userId);
        }
        if (StringUtils.isBlank(userId) || !userId.matches("\\d+")) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少快手 numeric user_id");
        }
        String cursor = StringUtils.defaultString(extra.get("cursor"));
        Map<String, String> query = SyTikHubResponses.query();
        SyTikHubResponses.putIfPresent(query, "user_id", userId);
        SyTikHubResponses.putIfPresent(query, "pcursor", cursor);
        SyTikHubResponses.putIfPresent(query, "sort", StringUtils.defaultIfBlank(extra.get("sort"), "latest"));
        log.info("[ks-sy-history] userId={} cursor={}", userId, cursor);
        try {
            String body = SyCommonClient.get(SyTikHubPaths.KUAISHOU_USER_POSTS, query);
            CommonEntity<AccountHistoryItem> entity = SyTikHubResponses.mapList(body,
                    AccountHistoryItem::buildFromKuaishou,
                    "$.data.feeds", "$.feeds", "$.data.list", "$.data.data.feeds", "$.data.photos");
            if (entity.getStatus() != CommonStatusEnum.STATUS_SUCCESS) {
                return entity;
            }
            String pcursor = SyTikHubResponses.firstText(body,
                    "$.data.pcursor", "$.pcursor", "$.data.data.pcursor");
            boolean more = SyTikHubResponses.pcursorHasMore(pcursor);
            entity.setHaseMore(more);
            entity.setNextUrl(more ? pcursor : null);
            return entity;
        } catch (Exception e) {
            log.warn("[ks-sy-history] failed: {}", e.getMessage());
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
