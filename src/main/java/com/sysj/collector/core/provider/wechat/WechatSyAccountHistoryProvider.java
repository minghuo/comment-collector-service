package com.sysj.collector.core.provider.wechat;

import com.alibaba.fastjson2.JSONObject;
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

/**
 * 微信公众号账号历史 - 尚亿通用代理（TikHub MP V2 {@code fetch_account_articles}）。
 *
 * <p>翻页：{@code offset} 为 base64 游标（首页留空），下一页取响应 {@code data.next_offset}；
 * {@code data.is_end} 为真即末页。TikHub 建议超时 ≥30s。
 */
@ProviderCapability({Capability.CURSOR_PAGING, Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "wechat", feature = "account_history", name = "公众号-尚亿账号历史",
        featureName = "公众号账号历史", ratePerSecond = 0.5, maxRetry = 2, priority = 40,
        timeoutMs = 35000)
@Slf4j
@Component("wechat_sy_account_history")
public class WechatSyAccountHistoryProvider implements AccountHistoryProvider {

    public static final String PROVIDER_KEY = "wechat_sy_account_history";

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<AccountHistoryItem> fetchHistory(AccountHistoryCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String username = StringUtils.firstNonBlank(
                extra.get(UserInfoKeys.USERNAME),
                extra.get("username"),
                request.resolveAccountId());
        if (StringUtils.isBlank(username)) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少公众号 username（gh_…）");
        }
        // TikHub：offset 是 base64 字符串游标，首页必须留空（不能传数字 0）
        String offset = StringUtils.firstNonBlank(extra.get("cursor"), extra.get("offset"), "");
        JSONObject bodyJson = new JSONObject();
        bodyJson.put("username", username);
        bodyJson.put("offset", offset);
        if (StringUtils.isNotBlank(extra.get("itemShowType"))) {
            try {
                bodyJson.put("item_show_type", Integer.parseInt(extra.get("itemShowType").trim()));
            } catch (NumberFormatException e) {
                bodyJson.put("item_show_type", 0);
            }
        }
        if (StringUtils.isNotBlank(extra.get("raw"))) {
            bodyJson.put("raw", Boolean.parseBoolean(extra.get("raw")));
        } else {
            // 精简结构字段更稳定（articles / next_offset / is_end）
            bodyJson.put("raw", false);
        }
        log.info("[wechat-sy-history] username={} offsetLen={}", username, offset.length());
        try {
            String body = SyCommonClient.postJson(SyTikHubPaths.WECHAT_MP_ACCOUNT_ARTICLES, bodyJson.toJSONString());
            CommonEntity<AccountHistoryItem> entity = SyTikHubResponses.mapList(body,
                    AccountHistoryItem::buildFromWechatMp,
                    "$.data.articles", "$.articles", "$.data.list", "$.data.data", "$.data.item");
            if (entity.getStatus() != CommonStatusEnum.STATUS_SUCCESS) {
                return entity;
            }
            String next = SyTikHubResponses.firstText(body,
                    "$.data.next_offset", "$.next_offset");
            boolean ended = SyTikHubResponses.isTruthy(SyTikHubResponses.firstText(body,
                    "$.data.is_end", "$.is_end"));
            boolean more = !ended && StringUtils.isNotBlank(next);
            entity.setHaseMore(more);
            entity.setNextUrl(more ? next : null);
            return entity;
        } catch (Exception e) {
            log.warn("[wechat-sy-history] failed: {}", e.getMessage());
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, e.getMessage());
        }
    }
}
