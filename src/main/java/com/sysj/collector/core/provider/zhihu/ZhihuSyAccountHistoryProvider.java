package com.sysj.collector.core.provider.zhihu;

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
 * 知乎账号历史 - 尚亿通用代理（TikHub Web {@code fetch_user_answers}）。
 */
@ProviderCapability({Capability.CURSOR_PAGING, Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "zhihu", feature = "account_history", name = "知乎-尚亿账号历史",
        featureName = "知乎账号历史", ratePerSecond = 1.0, maxRetry = 2, priority = 40)
@Slf4j
@Component("zhihu_sy_account_history")
public class ZhihuSyAccountHistoryProvider implements AccountHistoryProvider {

    public static final String PROVIDER_KEY = "zhihu_sy_account_history";

    private static final Pattern TOKEN = Pattern.compile("zhihu\\.com/people/([A-Za-z0-9_-]+)");

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<AccountHistoryItem> fetchHistory(AccountHistoryCollectRequest request) {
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
        String offset = StringUtils.firstNonBlank(extra.get("cursor"), extra.get("offset"), "0");
        String limit = StringUtils.defaultIfBlank(extra.get("count"),
                String.valueOf(Math.min(Math.max(request.resolveMaxCount(20), 1), 20)));
        Map<String, String> query = SyTikHubResponses.query();
        SyTikHubResponses.putIfPresent(query, "user_url_token", token);
        SyTikHubResponses.putIfPresent(query, "offset", offset);
        SyTikHubResponses.putIfPresent(query, "limit", limit);
        SyTikHubResponses.putIfPresent(query, "sort_type",
                StringUtils.defaultIfBlank(extra.get("sortType"), "created"));
        log.info("[zhihu-sy-history] token={} offset={}", token, offset);
        try {
            String body = SyCommonClient.get(SyTikHubPaths.ZHIHU_USER_ANSWERS, query);
            CommonEntity<AccountHistoryItem> entity = SyTikHubResponses.mapList(body,
                    AccountHistoryItem::buildFromZhihu,
                    "$.data.data", "$.data.answers", "$.answers");
            if (entity.getStatus() != CommonStatusEnum.STATUS_SUCCESS) {
                return entity;
            }
            boolean ended = SyTikHubResponses.isTruthy(SyTikHubResponses.firstText(body,
                    "$.data.paging.is_end", "$.paging.is_end", "$.data.is_end", "$.is_end"));
            int pageSize = entity.getDataList() == null ? 0 : entity.getDataList().size();
            boolean more = !ended && pageSize > 0
                    && (SyTikHubResponses.hasMore(body) || pageSize >= Integer.parseInt(limit));
            if (more) {
                try {
                    entity.setHaseMore(true);
                    entity.setNextUrl(String.valueOf(Integer.parseInt(offset) + pageSize));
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
            log.warn("[zhihu-sy-history] failed: {}", e.getMessage());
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
