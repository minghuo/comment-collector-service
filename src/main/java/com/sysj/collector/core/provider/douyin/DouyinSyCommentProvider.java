package com.sysj.collector.core.provider.douyin;

import com.sysj.collector.constants.SyTikHubPaths;
import com.sysj.collector.core.provider.Capability;
import com.sysj.collector.core.provider.CommentProvider;
import com.sysj.collector.core.provider.ProviderCapability;
import com.sysj.collector.core.provider.ProviderMeta;
import com.sysj.collector.core.provider.support.PlatformUrlIds;
import com.sysj.collector.core.provider.support.SyCommonClient;
import com.sysj.collector.core.provider.support.SyTikHubResponses;
import com.sysj.collector.model.Comment;
import com.sysj.collector.model.CommentCollectRequest;
import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.CommonStatusEnum;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 抖音评论 - 尚亿通用代理（TikHub App V3）。
 *
 * <p>Bean = {@code douyin_sy}。微信评论已有专用 Sy 路径，本类走 {@code /api/v1/common/}。
 *
 * <p>{@code PlatformCursorKeys} 中 {@code douyin:comment} 为 {@code PAGE_INCREMENT}，
 * 与 {@link DouyinLocalCrawlerProvider} 对齐：用 {@code page} 换算 TikHub {@code cursor=(page-1)*count}，
 * 有更多时 {@code nextUrl = page + 1}（自动翻页忽略 TikHub 原始 cursor）。
 */
@ProviderCapability({Capability.COMMENT, Capability.SUB_COMMENT, Capability.PAGE_PAGING, Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "douyin", feature = "comment", name = "抖音-尚亿通用接口",
        featureName = "抖音评论采集", ratePerSecond = 1.0, maxRetry = 2, priority = 40)
@Slf4j
@Component("douyin_sy")
public class DouyinSyCommentProvider implements CommentProvider {

    public static final String PROVIDER_KEY = "douyin_sy";

    private static final int DEFAULT_COUNT = 20;

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<Comment> fetchComments(CommentCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String awemeId = PlatformUrlIds.douyin(extra.get("mid"), request.getFromUrl(), request.getTargetId());
        if (StringUtils.isBlank(awemeId)) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少抖音 aweme_id");
        }
        String commentId = StringUtils.trimToNull(extra.get("commentId"));
        int page = Math.max(1, parseInt(extra.get("page"), 1));
        // TikHub：count 必须保持默认 20，否则上游可能 BUG
        int count = DEFAULT_COUNT;
        // 页码契约：cursor = (page-1)*count；若调用方显式传 cursor 且未传 page，则尊重 cursor
        String cursor;
        if (StringUtils.isNotBlank(extra.get("cursor")) && StringUtils.isBlank(extra.get("page"))) {
            cursor = extra.get("cursor").trim();
        } else {
            cursor = String.valueOf((page - 1) * count);
        }
        Map<String, String> query = SyTikHubResponses.query();
        String path;
        if (commentId != null) {
            path = SyTikHubPaths.DOUYIN_COMMENT_REPLIES;
            SyTikHubResponses.putIfPresent(query, "item_id", awemeId);
            SyTikHubResponses.putIfPresent(query, "comment_id", commentId);
        } else {
            path = SyTikHubPaths.DOUYIN_COMMENTS;
            SyTikHubResponses.putIfPresent(query, "aweme_id", awemeId);
        }
        SyTikHubResponses.putIfPresent(query, "cursor", cursor);
        SyTikHubResponses.putIfPresent(query, "count", String.valueOf(count));
        log.info("[douyin-sy] comment awemeId={} commentId={} page={} cursor={}", awemeId, commentId, page, cursor);
        try {
            String body = SyCommonClient.get(path, query);
            CommonEntity<Comment> entity = SyTikHubResponses.mapList(body,
                    raw -> Comment.buildFromDouyinLocal(raw, awemeId, commentId),
                    "$.data.comments", "$.comments", "$.data.data.comments");
            if (entity.getStatus() != CommonStatusEnum.STATUS_SUCCESS) {
                return entity;
            }
            boolean pageHadItems = entity.getDataList() != null && !entity.getDataList().isEmpty();
            boolean more = pageHadItems && (SyTikHubResponses.hasMore(body)
                    || SyTikHubResponses.hasMore(SyTikHubResponses.dataJson(body)));
            entity.setHaseMore(more);
            entity.setNextUrl(more ? String.valueOf(page + 1) : null);
            return entity;
        } catch (Exception e) {
            log.warn("[douyin-sy] failed: {}", e.getMessage());
            return SyTikHubResponses.transientFail(e.getMessage());
        }
    }

    private static int parseInt(String raw, int def) {
        try {
            return Integer.parseInt(StringUtils.defaultIfBlank(raw, String.valueOf(def)).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
