package com.sysj.collector.core.provider.zhihu;

import com.sysj.collector.constants.SyTikHubPaths;
import com.sysj.collector.core.provider.Capability;
import com.sysj.collector.core.provider.CommentProvider;
import com.sysj.collector.core.provider.ProviderCapability;
import com.sysj.collector.core.provider.ProviderMeta;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 知乎评论 - 尚亿通用代理（TikHub Web comment V5）。
 *
 * <p>{@code offset} 为不透明游标（示例 {@code 1739257701_11108372663_0}），首页留空，
 * 不可用页码算术。更多判定看 {@code paging.is_end}。
 */
@ProviderCapability({Capability.COMMENT, Capability.SUB_COMMENT, Capability.CURSOR_PAGING, Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "zhihu", feature = "comment", name = "知乎-尚亿通用接口",
        featureName = "知乎评论采集", ratePerSecond = 1.0, maxRetry = 2, priority = 40)
@Slf4j
@Component("zhihu_sy")
public class ZhihuSyCommentProvider implements CommentProvider {

    public static final String PROVIDER_KEY = "zhihu_sy";

    private static final Pattern ANSWER = Pattern.compile("/answer/(\\d+)");
    private static final Pattern OFFSET_IN_URL = Pattern.compile("[?&]offset=([^&]+)");

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<Comment> fetchComments(CommentCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String commentId = StringUtils.trimToNull(extra.get("commentId"));
        String answerId = StringUtils.firstNonBlank(extra.get("mid"), extra.get("answerId"),
                extractAnswerId(request.getFromUrl()), request.getTargetId());
        // 首页 offset 必须是空串，不能默认 "0"
        String offset = StringUtils.firstNonBlank(extra.get("cursor"), extra.get("offset"), "");
        String limit = StringUtils.defaultIfBlank(extra.get("count"), "20");
        Map<String, String> query = SyTikHubResponses.query();
        SyTikHubResponses.putIfPresent(query, "order_by",
                StringUtils.defaultIfBlank(extra.get("orderBy"), "score"));
        SyTikHubResponses.putIfPresent(query, "limit", limit);
        SyTikHubResponses.putIfPresent(query, "offset", offset);
        String path;
        if (commentId != null) {
            path = SyTikHubPaths.ZHIHU_SUB_COMMENTS;
            SyTikHubResponses.putIfPresent(query, "comment_id", commentId);
        } else {
            if (StringUtils.isBlank(answerId) || !answerId.matches("\\d+")) {
                return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少知乎 answer_id");
            }
            path = SyTikHubPaths.ZHIHU_COMMENTS;
            SyTikHubResponses.putIfPresent(query, "answer_id", answerId);
        }
        log.info("[zhihu-sy] comment answerId={} commentId={} offset={}", answerId, commentId, offset);
        try {
            String body = SyCommonClient.get(path, query);
            CommonEntity<Comment> entity = SyTikHubResponses.mapList(body,
                    raw -> Comment.buildFromZhihu(raw, answerId, commentId),
                    "$.data.data", "$.data.comments", "$.comments");
            if (entity.getStatus() != CommonStatusEnum.STATUS_SUCCESS) {
                return entity;
            }
            String next = nextOffset(body);
            boolean ended = SyTikHubResponses.isTruthy(SyTikHubResponses.firstText(body,
                    "$.data.paging.is_end", "$.paging.is_end", "$.data.is_end", "$.is_end"));
            boolean pageHadItems = entity.getDataList() != null && !entity.getDataList().isEmpty();
            boolean more = pageHadItems && !ended
                    && StringUtils.isNotBlank(next) && !StringUtils.equals(next, offset);
            if (!more && pageHadItems && !ended) {
                // 部分响应只有 has_more：仍要求 next 相对 offset 前进
                more = SyTikHubResponses.hasMore(body) && StringUtils.isNotBlank(next)
                        && !StringUtils.equals(next, offset);
            }
            entity.setHaseMore(more);
            entity.setNextUrl(more ? next : null);
            return entity;
        } catch (Exception e) {
            log.warn("[zhihu-sy] failed: {}", e.getMessage());
            return SyTikHubResponses.transientFail(e.getMessage());
        }
    }

    static String nextOffset(String body) {
        String direct = SyTikHubResponses.firstText(body,
                "$.data.paging.next_offset", "$.paging.next_offset",
                "$.data.offset", "$.offset", "$.data.paging.offset");
        if (StringUtils.isNotBlank(direct)) {
            return direct;
        }
        String nextUrl = SyTikHubResponses.firstText(body,
                "$.data.paging.next", "$.paging.next", "$.data.next");
        if (StringUtils.isBlank(nextUrl)) {
            return null;
        }
        Matcher m = OFFSET_IN_URL.matcher(nextUrl);
        if (m.find()) {
            try {
                return java.net.URLDecoder.decode(m.group(1), java.nio.charset.StandardCharsets.UTF_8);
            } catch (Exception e) {
                return m.group(1);
            }
        }
        return null;
    }

    private static String extractAnswerId(String url) {
        if (StringUtils.isBlank(url)) {
            return null;
        }
        Matcher m = ANSWER.matcher(url);
        return m.find() ? m.group(1) : null;
    }
}
