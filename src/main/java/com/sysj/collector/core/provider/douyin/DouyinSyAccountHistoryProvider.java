package com.sysj.collector.core.provider.douyin;

import com.sysj.collector.constants.SyTikHubPaths;
import com.sysj.collector.core.provider.AccountHistoryProvider;
import com.sysj.collector.core.provider.Capability;
import com.sysj.collector.core.provider.ProviderCapability;
import com.sysj.collector.core.provider.ProviderMeta;
import com.sysj.collector.core.provider.support.SyCommonClient;
import com.sysj.collector.core.provider.support.SyTikHubResponses;
import com.sysj.collector.core.provider.support.UserInfoKeys;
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
 * 抖音账号历史 - 尚亿通用代理（TikHub App V3 {@code fetch_user_post_videos}）。
 */
@ProviderCapability({Capability.CURSOR_PAGING, Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "douyin", feature = "account_history", name = "抖音-尚亿账号历史",
        featureName = "抖音账号历史", ratePerSecond = 1.0, maxRetry = 2, priority = 40)
@Slf4j
@Component("douyin_sy_account_history")
public class DouyinSyAccountHistoryProvider implements AccountHistoryProvider {

    public static final String PROVIDER_KEY = "douyin_sy_account_history";

    private static final Pattern SEC_UID = Pattern.compile("(?:sec_uid=|/user/)([A-Za-z0-9_-]{20,})");

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<AccountHistoryItem> fetchHistory(AccountHistoryCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String secUserId = resolveSecUserId(request, extra);
        if (StringUtils.isBlank(secUserId)) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少抖音 sec_user_id");
        }
        String cursor = resolveCursor(extra);
        int count = Math.clamp(request.resolveMaxCount(20), 1, 20);
        Map<String, String> query = SyTikHubResponses.query();
        SyTikHubResponses.putIfPresent(query, "sec_user_id", secUserId);
        SyTikHubResponses.putIfPresent(query, "max_cursor", cursor);
        SyTikHubResponses.putIfPresent(query, "count", String.valueOf(count));
        SyTikHubResponses.putIfPresent(query, "sort_type", StringUtils.defaultIfBlank(extra.get("sortType"), "0"));
        SyTikHubResponses.putIfPresent(query, "channel", StringUtils.defaultIfBlank(extra.get("channel"), "normal"));
        log.info("[douyin-sy-history] secUserId={} cursor={} count={}", secUserId, cursor, count);
        try {
            String body = SyCommonClient.get(SyTikHubPaths.DOUYIN_USER_POSTS, query);
            CommonEntity<AccountHistoryItem> entity = SyTikHubResponses.mapList(body,
                    AccountHistoryItem::buildFromDouyin,
                    "$.data.aweme_list", "$.aweme_list", "$.data.data.aweme_list");
            if (entity.getStatus() != CommonStatusEnum.STATUS_SUCCESS) {
                return entity;
            }
            return applyPaging(entity, body);
        } catch (Exception e) {
            log.warn("[douyin-sy-history] failed: {}", e.getMessage());
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, e.getMessage());
        }
    }

    /**
     * sec_user_id：extra.secUserId / sec_user_id → accountId → fromUrl 主页。
     * 若值里带路径或 query，再尝试正则提取。
     */
    static String resolveSecUserId(AccountHistoryCollectRequest request, Map<String, String> extra) {
        Map<String, String> safeExtra = extra == null ? Map.of() : extra;
        String secUserId = StringUtils.firstNonBlank(
                safeExtra.get(UserInfoKeys.SEC_USER_ID),
                safeExtra.get("sec_user_id"),
                request == null ? null : request.resolveAccountId(),
                extractSecUid(request == null ? null : request.getFromUrl()));
        if (StringUtils.isBlank(secUserId) || secUserId.contains("/") || secUserId.contains("?")) {
            Matcher m = SEC_UID.matcher(StringUtils.defaultString(secUserId));
            secUserId = m.find() ? m.group(1) : extractSecUid(secUserId);
        }
        return StringUtils.trimToNull(secUserId);
    }

    /** 翻页游标：extra.cursor → max_cursor，缺省 {@code "0"}（首页）。 */
    static String resolveCursor(Map<String, String> extra) {
        Map<String, String> safeExtra = extra == null ? Map.of() : extra;
        return StringUtils.firstNonBlank(safeExtra.get("cursor"), safeExtra.get("max_cursor"), "0");
    }

    /**
     * 用响应里的 {@code max_cursor} 覆盖通用游标，避免 {@code $.cursor} 抢键。
     */
    static CommonEntity<AccountHistoryItem> applyPaging(CommonEntity<AccountHistoryItem> entity, String body) {
        if (entity == null) {
            return null;
        }
        boolean more = SyTikHubResponses.hasMore(body)
                || SyTikHubResponses.hasMore(SyTikHubResponses.dataJson(body));
        String next = SyTikHubResponses.douyinMaxCursor(body);
        if (more && StringUtils.isNotBlank(next)) {
            entity.setHaseMore(true);
            entity.setNextUrl(next);
        } else {
            entity.setHaseMore(false);
            entity.setNextUrl(null);
        }
        return entity;
    }

    static String extractSecUid(String url) {
        if (StringUtils.isBlank(url)) {
            return null;
        }
        Matcher m = SEC_UID.matcher(url);
        return m.find() ? m.group(1) : null;
    }
}
