package com.sysj.collector.core.provider.bilibili;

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
 * B站账号历史 - 尚亿通用代理（TikHub App {@code fetch_user_videos}）。
 */
@ProviderCapability({Capability.PAGE_PAGING, Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "bilibili", feature = "account_history", name = "B站-尚亿账号历史",
        featureName = "B站账号历史", ratePerSecond = 1.0, maxRetry = 2, priority = 40)
@Slf4j
@Component("bilibili_sy_account_history")
public class BiliSyAccountHistoryProvider implements AccountHistoryProvider {

    public static final String PROVIDER_KEY = "bilibili_sy_account_history";

    private static final Pattern SPACE = Pattern.compile("space\\.bilibili\\.com/(\\d+)");

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<AccountHistoryItem> fetchHistory(AccountHistoryCollectRequest request) {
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
        String page = StringUtils.firstNonBlank(extra.get("page"), extra.get("cursor"), "1");
        String ps = StringUtils.defaultIfBlank(extra.get("count"),
                String.valueOf(Math.min(Math.max(request.resolveMaxCount(20), 1), 50)));
        Map<String, String> query = SyTikHubResponses.query();
        SyTikHubResponses.putIfPresent(query, "user_id", userId);
        SyTikHubResponses.putIfPresent(query, "page", page);
        SyTikHubResponses.putIfPresent(query, "ps", ps);
        SyTikHubResponses.putIfPresent(query, "post_filter",
                StringUtils.defaultIfBlank(extra.get("postFilter"), "archive"));
        log.info("[bili-sy-history] userId={} page={} ps={}", userId, page, ps);
        try {
            String body = SyCommonClient.get(SyTikHubPaths.BILI_USER_VIDEOS, query);
            CommonEntity<AccountHistoryItem> entity = SyTikHubResponses.mapList(body,
                    AccountHistoryItem::buildFromBilibili,
                    "$.data.list.vlist", "$.data.vlist", "$.data.list", "$.data.item",
                    "$.list", "$.data.data.list");
            if (entity.getStatus() != CommonStatusEnum.STATUS_SUCCESS) {
                return entity;
            }
            int pageSize = entity.getDataList() == null ? 0 : entity.getDataList().size();
            int psNum;
            try {
                psNum = Integer.parseInt(ps.trim());
            } catch (NumberFormatException e) {
                psNum = 20;
            }
            boolean more = SyTikHubResponses.hasMore(body)
                    || Boolean.TRUE.equals(entity.getHaseMore())
                    || pageSize >= psNum;
            // PAGE_INCREMENT：AutoPagingPolicy 主要看 hasMore；nextUrl 写 page+1 便于调试
            if (more && pageSize > 0) {
                try {
                    entity.setHaseMore(true);
                    entity.setNextUrl(String.valueOf(Integer.parseInt(page) + 1));
                } catch (NumberFormatException e) {
                    entity.setHaseMore(false);
                    entity.setNextUrl(null);
                }
            } else {
                entity.setHaseMore(false);
                entity.setNextUrl(null);
            }
            return entity;
        } catch (Exception e) {
            log.warn("[bili-sy-history] failed: {}", e.getMessage());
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
