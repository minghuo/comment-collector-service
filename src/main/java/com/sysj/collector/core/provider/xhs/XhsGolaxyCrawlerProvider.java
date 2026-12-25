package com.sysj.collector.core.provider.xhs;

import com.sysj.collector.constants.GolaxyConstants;
import com.sysj.collector.core.provider.Capability;
import com.sysj.collector.core.provider.CommentProvider;
import com.sysj.collector.core.provider.ProviderCapability;
import com.sysj.collector.core.provider.ProviderMeta;
import com.sysj.collector.core.provider.support.GolaxyCommentResponses;
import com.sysj.collector.core.provider.support.HttpUtilProvider;
import com.sysj.collector.core.provider.support.PlatformUrlIds;
import com.sysj.collector.core.provider.support.ProviderUrls;
import com.sysj.collector.model.Comment;
import com.sysj.collector.model.CommentCollectRequest;
import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.CommonStatusEnum;
import com.sysj.http.HttpUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 小红书 - 中科天玑供应商。
 *
 * <p>Bean 名称 = {@code xhs_golaxy}。游标型翻页；上游瞬时失败语义见 {@link GolaxyCommentResponses}。
 *
 * <h3>入参（{@code request.extra}）</h3>
 * <ul>
 *   <li>{@code mid} —— 笔记 id；为空时回退 {@code request.targetId}（必填）</li>
 *   <li>{@code cursor} —— 上一页返回的游标，首次不传</li>
 *   <li>{@code commentId} —— 父评论 id，传了则采子评论</li>
 * </ul>
 */
@ProviderCapability({ Capability.COMMENT, Capability.SUB_COMMENT, Capability.CURSOR_PAGING, Capability.SYNC_SUPPORTED })
@ProviderMeta(platform = "xhs", feature = "comment", name = "小红书-中科天玑接口")
@Slf4j
@Component("xhs_golaxy")
public class XhsGolaxyCrawlerProvider implements CommentProvider {

    private static final HttpUtil httpUtil = HttpUtilProvider.apiClient();

    @Override
    public String providerKey() {
        return "xhs_golaxy";
    }

    @Override
    public CommonEntity<Comment> fetchComments(CommentCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String mid = resolveXhsMid(extra.get("mid"), request.getFromUrl(), request.getTargetId());
        String commentId = extra.get("commentId");
        String cursor = extra.get("cursor");
        log.info("[xhs-golaxy] 采集开始: mid={} commentId={} cursor={}", mid, commentId, cursor);

        if (StringUtils.isBlank(mid)) {
            return CommonEntity.<Comment>builder().haseMore(false)
                    .status(CommonStatusEnum.STATUS_PARAM).build();
        }
        String apiUrl;
        if (StringUtils.isNotBlank(commentId)) {
            apiUrl = String.format("%s/reply/xiaohongshu/v2?apiKey=%s&video_id=%s&comment_id=%s",
                    GolaxyConstants.COMMENT_BASE_URL, GolaxyConstants.COMMENT_API_KEY,
                    ProviderUrls.encodeParam(mid), ProviderUrls.encodeParam(commentId));
        } else {
            apiUrl = String.format("%s/xiaohongshu/v2?apiKey=%s&video_id=%s",
                    GolaxyConstants.COMMENT_BASE_URL, GolaxyConstants.COMMENT_API_KEY,
                    ProviderUrls.encodeParam(mid));
        }
        if (StringUtils.isNotBlank(cursor)) {
            apiUrl = apiUrl + "&cursor=" + ProviderUrls.encodeParam(cursor);
        }
        return fetch(apiUrl, cursor);
    }

    private CommonEntity<Comment> fetch(String apiUrl, String requestCursor) {
        try {
            String body = httpUtil.getString(apiUrl, false);
            CommonEntity<Comment> entity = GolaxyCommentResponses.parse(
                    body, Comment::buildFromGolaxy, GolaxyCommentResponses.NextMode.CURSOR, 1,
                    requestCursor);
            if (entity.getStatus() != CommonStatusEnum.STATUS_SUCCESS) {
                log.warn("{} {}", providerKey(), entity.getMsg());
            }
            return entity;
        } catch (Exception e) {
            log.warn("[xhs-golaxy] 请求失败: {}", e.getMessage());
            return GolaxyCommentResponses.transientFail("请求异常: " + e.getMessage());
        }
    }

    private static String resolveXhsMid(String explicitMid, String fromUrl, String targetId) {
        String id = PlatformUrlIds.xhs(explicitMid, fromUrl, targetId);
        return StringUtils.isNotBlank(id)
                ? id
                : ProviderUrls.resolveMid(explicitMid, fromUrl, targetId);
    }
}
