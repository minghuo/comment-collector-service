package com.sysj.collector.core.provider.xhs;

import com.sysj.collector.constants.SyTikHubPaths;
import com.sysj.collector.core.provider.Capability;
import com.sysj.collector.core.provider.CommentProvider;
import com.sysj.collector.core.provider.ProviderCapability;
import com.sysj.collector.core.provider.ProviderMeta;
import com.sysj.collector.core.provider.support.PagingAdvanceGuard;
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
 * 小红书评论 - 尚亿通用代理（TikHub App V2）。
 *
 * <p>翻页需同时回传 {@code cursor}+{@code index}+{@code pageArea}。自动翻页只有一个
 * {@code extra.cursor} 槽位，因此把三者编码为 {@code cursor||index||pageArea}。
 *
 * <p>假 hasMore 收敛：即使上游 {@code has_more=true}，也要求 <b>cursor 相对请求有前进</b>，
 * 且本页有数据；仅 index 变化不算前进（避免空转至 max-pages）。
 */
@ProviderCapability({Capability.COMMENT, Capability.SUB_COMMENT, Capability.CURSOR_PAGING, Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "xhs", feature = "comment", name = "小红书-尚亿通用接口",
        featureName = "小红书评论采集", ratePerSecond = 1.0, maxRetry = 2, priority = 40)
@Slf4j
@Component("xhs_sy")
public class XhsSyCommentProvider implements CommentProvider {

    public static final String PROVIDER_KEY = "xhs_sy";

    private static final String SEP = "||";

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<Comment> fetchComments(CommentCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String noteId = PlatformUrlIds.xhs(extra.get("mid"), request.getFromUrl(), request.getTargetId());
        String shareText = StringUtils.firstNonBlank(extra.get("shareText"), request.getFromUrl());
        if (StringUtils.isBlank(noteId) && StringUtils.isBlank(shareText)) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少小红书 note_id / share_text");
        }
        String commentId = StringUtils.trimToNull(extra.get("commentId"));
        String[] paging = decodePaging(extra);
        Map<String, String> query = SyTikHubResponses.query();
        SyTikHubResponses.putIfPresent(query, "note_id", noteId);
        SyTikHubResponses.putIfPresent(query, "share_text", shareText);
        SyTikHubResponses.putIfPresent(query, "cursor", paging[0]);
        SyTikHubResponses.putIfPresent(query, "index", paging[1]);
        SyTikHubResponses.putIfPresent(query, "pageArea", paging[2]);
        SyTikHubResponses.putIfPresent(query, "sort_strategy",
                StringUtils.defaultIfBlank(extra.get("sortStrategy"), "latest_v2"));
        String path = commentId == null ? SyTikHubPaths.XHS_COMMENTS : SyTikHubPaths.XHS_SUB_COMMENTS;
        if (commentId != null) {
            SyTikHubResponses.putIfPresent(query, "comment_id", commentId);
        }
        log.info("[xhs-sy] comment noteId={} commentId={} cursor={} index={} pageArea={}",
                noteId, commentId, paging[0], paging[1], paging[2]);
        try {
            String body = SyCommonClient.get(path, query);
            String mid = StringUtils.defaultIfBlank(noteId, request.getTargetId());
            CommonEntity<Comment> entity = SyTikHubResponses.mapList(body,
                    raw -> Comment.buildFromXhsSy(raw, mid, commentId),
                    "$.data.data.comments", "$.data.comments", "$.comments", "$.data.comment_list");
            if (entity.getStatus() != CommonStatusEnum.STATUS_SUCCESS) {
                return entity;
            }
            String nextCursor = SyTikHubResponses.firstText(body,
                    "$.data.data.cursor", "$.data.cursor", "$.cursor");
            String nextIndex = SyTikHubResponses.firstText(body,
                    "$.data.data.index", "$.data.index", "$.index");
            String nextArea = SyTikHubResponses.firstText(body,
                    "$.data.data.pageArea", "$.data.pageArea", "$.pageArea");
            Boolean flag = SyTikHubResponses.hasMoreFlag(body);
            boolean upstreamMore = flag != null ? flag
                    : (StringUtils.isNotBlank(nextCursor) && !StringUtils.equals(nextCursor, paging[0]));
            boolean pageHadItems = entity.getDataList() != null && !entity.getDataList().isEmpty();
            // 必须以 cursor 前进为准，不认单独的 index 变化
            boolean more = PagingAdvanceGuard.allowContinue(
                    upstreamMore, nextCursor, paging[0], pageHadItems);
            if (more) {
                entity.setHaseMore(true);
                entity.setNextUrl(encodePaging(
                        nextCursor,
                        StringUtils.defaultIfBlank(nextIndex, paging[1]),
                        StringUtils.defaultIfBlank(nextArea, paging[2])));
            } else {
                entity.setHaseMore(false);
                entity.setNextUrl(null);
            }
            return entity;
        } catch (Exception e) {
            log.warn("[xhs-sy] failed: {}", e.getMessage());
            return SyTikHubResponses.transientFail(e.getMessage());
        }
    }

    /** @return [cursor, index, pageArea] */
    static String[] decodePaging(Map<String, String> extra) {
        String packed = StringUtils.defaultString(extra.get("cursor"));
        if (packed.contains(SEP)) {
            String[] parts = packed.split("\\|\\|", -1);
            return new String[]{
                    parts[0],
                    parts.length > 1 && StringUtils.isNotBlank(parts[1]) ? parts[1] : "0",
                    parts.length > 2 && StringUtils.isNotBlank(parts[2]) ? parts[2] : "UNFOLDED"
            };
        }
        return new String[]{
                packed,
                StringUtils.defaultIfBlank(extra.get("index"), "0"),
                StringUtils.defaultIfBlank(extra.get("pageArea"), "UNFOLDED")
        };
    }

    static String encodePaging(String cursor, String index, String pageArea) {
        return StringUtils.defaultString(cursor) + SEP
                + StringUtils.defaultIfBlank(index, "0") + SEP
                + StringUtils.defaultIfBlank(pageArea, "UNFOLDED");
    }
}
