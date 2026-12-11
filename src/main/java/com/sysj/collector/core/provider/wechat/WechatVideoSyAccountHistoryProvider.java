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
 * 微信视频号账号历史 - 尚亿通用代理（TikHub Channels V2 {@code fetch_user_videos}）。
 */
@ProviderCapability({Capability.CURSOR_PAGING, Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "wechat_video", feature = "account_history", name = "视频号-尚亿账号历史",
        featureName = "视频号账号历史", ratePerSecond = 0.5, maxRetry = 2, priority = 40,
        timeoutMs = 35000)
@Slf4j
@Component("wechat_video_sy_account_history")
public class WechatVideoSyAccountHistoryProvider implements AccountHistoryProvider {

    public static final String PROVIDER_KEY = "wechat_video_sy_account_history";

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
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少视频号 username（v2_…@finder）");
        }
        String buffer = StringUtils.firstNonBlank(extra.get("buffer"), extra.get("last_buffer"),
                extra.get("cursor"));
        JSONObject bodyJson = new JSONObject();
        bodyJson.put("username", username);
        if (StringUtils.isNotBlank(buffer)) {
            bodyJson.put("last_buffer", buffer);
        }
        if (StringUtils.isNotBlank(extra.get("raw"))) {
            bodyJson.put("raw", Boolean.parseBoolean(extra.get("raw")));
        }
        log.info("[wechat-video-sy-history] username={} hasBuffer={}", username, StringUtils.isNotBlank(buffer));
        try {
            String body = SyCommonClient.postJson(SyTikHubPaths.WECHAT_CHANNELS_USER_VIDEOS, bodyJson.toJSONString());
            CommonEntity<AccountHistoryItem> entity = SyTikHubResponses.mapList(body,
                    AccountHistoryItem::buildFromWechatChannels,
                    "$.data.object", "$.object", "$.data.list", "$.data.data", "$.data.videos");
            if (entity.getStatus() == CommonStatusEnum.STATUS_SUCCESS) {
                // 仅以 up_continue / has_more 判定是否续页；last_buffer 只作 nextUrl，不能单独抬 more
                boolean more = SyTikHubResponses.hasMore(body,
                        "$.data.up_continue", "$.up_continue", "$.has_more", "$.data.has_more");
                String next = SyTikHubResponses.firstText(body,
                        "$.data.last_buffer", "$.last_buffer", "$.data.pagination.buffer",
                        "$.data.buffer");
                if (more && StringUtils.isNotBlank(next)) {
                    entity.setHaseMore(true);
                    entity.setNextUrl(next);
                } else {
                    entity.setHaseMore(false);
                    entity.setNextUrl(null);
                }
            }
            return entity;
        } catch (Exception e) {
            log.warn("[wechat-video-sy-history] failed: {}", e.getMessage());
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, e.getMessage());
        }
    }
}
