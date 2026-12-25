package com.sysj.collector.core.provider.xhs;

import com.sysj.collector.constants.SyTikHubPaths;
import com.sysj.collector.core.provider.AccountHistoryProvider;
import com.sysj.collector.core.provider.Capability;
import com.sysj.collector.core.provider.ProviderCapability;
import com.sysj.collector.core.provider.ProviderMeta;
import com.sysj.collector.core.provider.support.AccountHistoryKeys;
import com.sysj.collector.core.provider.support.PagingAdvanceGuard;
import com.sysj.collector.core.provider.support.SyCommonClient;
import com.sysj.collector.core.provider.support.SyTikHubResponses;
import com.sysj.collector.model.AccountHistoryCollectRequest;
import com.sysj.collector.model.AccountHistoryItem;
import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.CommonStatusEnum;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 小红书账号历史 - 尚亿通用代理（TikHub App V2 {@code get_user_posted_notes}）。
 *
 * <p>下一页游标取自列表末条 {@code $.data.data.notes[-1].cursor}（常为 note_id），
 * 而非顶层 {@code cursor}。
 */
@ProviderCapability({Capability.CURSOR_PAGING, Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "xhs", feature = "account_history", name = "小红书-尚亿账号历史",
        featureName = "小红书账号历史", ratePerSecond = 1.0, maxRetry = 2, priority = 40)
@Slf4j
@Component("xhs_sy_account_history")
public class XhsSyAccountHistoryProvider implements AccountHistoryProvider {

    public static final String PROVIDER_KEY = "xhs_sy_account_history";

    private static final Pattern USER_ID = Pattern.compile("/user/profile/([0-9a-fA-F]{24})");

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<AccountHistoryItem> fetchHistory(AccountHistoryCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String userId = resolveUserId(request, extra);
        String shareText = StringUtils.firstNonBlank(extra.get("shareText"),
                request == null ? null : request.getFromUrl());
        if (StringUtils.isBlank(userId) && StringUtils.isBlank(shareText)) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少小红书 user_id / share_text");
        }
        String cursor = StringUtils.defaultString(extra.get(AccountHistoryKeys.XHS_CURSOR));
        Map<String, String> query = SyTikHubResponses.query();
        SyTikHubResponses.putIfPresent(query, "user_id", userId);
        SyTikHubResponses.putIfPresent(query, "share_text", shareText);
        SyTikHubResponses.putIfPresent(query, "cursor", cursor);
        log.info("[xhs-sy-history] userId={} cursor={}", userId, cursor);
        try {
            String body = SyCommonClient.get(SyTikHubPaths.XHS_USER_POSTS, query);
            CommonEntity<AccountHistoryItem> entity = SyTikHubResponses.mapList(body,
                    AccountHistoryItem::buildFromXhs,
                    "$.data.data.notes", "$.data.notes", "$.notes", "$.data.note_list");
            if (entity.getStatus() != CommonStatusEnum.STATUS_SUCCESS) {
                return entity;
            }
            return applyPaging(entity, body, cursor);
        } catch (Exception e) {
            log.warn("[xhs-sy-history] failed: {}", e.getMessage());
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, e.getMessage());
        }
    }

    /**
     * userId：extra.accountId → request.accountId → fromUrl {@code /user/profile/{24hex}}。
     * 若值含路径/query，再尝试正则提取。
     */
    static String resolveUserId(AccountHistoryCollectRequest request, Map<String, String> extra) {
        Map<String, String> safeExtra = extra == null ? Map.of() : extra;
        String userId = StringUtils.firstNonBlank(
                safeExtra.get(AccountHistoryKeys.ACCOUNT_ID),
                request == null ? null : request.resolveAccountId(),
                extractUserId(request == null ? null : request.getFromUrl()));
        if (StringUtils.isNotBlank(userId) && (userId.contains("/") || userId.contains("?"))) {
            userId = extractUserId(userId);
        }
        return StringUtils.trimToNull(userId);
    }

    /**
     * 下一页游标取自列表末条 {@code cursor}/{@code id}（常为 note_id），
     * 而非顶层 {@code cursor}；与当前 cursor 相同或无列表则视为没有更多。
     */
    static CommonEntity<AccountHistoryItem> applyPaging(CommonEntity<AccountHistoryItem> entity,
                                                        String body, String currentCursor) {
        if (entity == null) {
            return null;
        }
        String next = lastNoteCursor(body);
        boolean pageHadItems = entity.getDataList() != null && !entity.getDataList().isEmpty();
        // 假 hasMore：必须 cursor 前进且本页有数据；不再单独信任上游 has_more
        boolean more = PagingAdvanceGuard.allowContinue(
                SyTikHubResponses.hasMore(body) || StringUtils.isNotBlank(next),
                next, currentCursor, pageHadItems);
        entity.setHaseMore(more);
        entity.setNextUrl(more ? next : null);
        return entity;
    }

    static String lastNoteCursor(String body) {
        List<String> notes = SyTikHubResponses.firstList(body,
                "$.data.data.notes", "$.data.notes", "$.notes");
        if (notes.isEmpty()) {
            return SyTikHubResponses.cursor(body);
        }
        String last = notes.get(notes.size() - 1);
        return SyTikHubResponses.firstText(last, "$.cursor", "$.id", "$.note_id", "$.noteId");
    }

    static String extractUserId(String url) {
        if (StringUtils.isBlank(url)) {
            return null;
        }
        Matcher m = USER_ID.matcher(url);
        return m.find() ? m.group(1) : null;
    }
}
