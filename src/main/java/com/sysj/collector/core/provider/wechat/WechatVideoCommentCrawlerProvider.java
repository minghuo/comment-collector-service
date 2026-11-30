package com.sysj.collector.core.provider.wechat;

import com.bewilder.parser.CommonParser;
import com.bewilder.tools.CommonTools;
import com.bewilder.tools.URLCodeUtil;
import com.sysj.collector.constants.SyConstants;
import com.sysj.collector.core.provider.CommentProvider;
import com.sysj.collector.core.provider.Capability;
import com.sysj.collector.core.provider.ProviderCapability;
import com.sysj.collector.core.provider.ProviderMeta;
import com.sysj.collector.core.provider.support.ProviderHeaders;
import com.sysj.collector.exception.CollectorException;
import com.sysj.collector.model.Comment;
import com.sysj.collector.model.CommentCollectRequest;
import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.CommonStatusEnum;
import com.sysj.collector.core.provider.support.HttpUtilProvider;
import com.sysj.http.HttpUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 微信视频号 - 视频评论供应商（系统接口）。
 *
 * <p>Bean 名称 = {@code wechat_video_sy}。
 *
 * <p>实现对照 {@code auto-task-web} 的 {@code WechatVideoSyCrawler.getArticleComment}：
 * 调用 {@code api_hub/api/v1/wechat-channels/video/comments}，用 {@code data.last_buffer} 作为翻页游标，
 * {@code data.has_more} 判断是否还有下一页，失败重试 3 次（每次间隔 1s）。
 *
 * <h3>入参（{@code request.extra}）</h3>
 * <ul>
 *   <li>{@code videoId} —— 视频 id；为空时回退 {@code request.targetId}（必填）。
 *       评论上游只接受<strong>数字 mid</strong>；若传入/链接解析出的是 {@code export/xxx}、
 *       {@code finder-preview/pages/sph?id=} 短 id 等非数字形态，会先走互动量 complete 换 mid。</li>
 *   <li>{@code buffer} —— 上一页返回的 {@code last_buffer}，首次不传</li>
 *   <li>{@code commentId} —— 父评论 id，传了则采该评论的回复</li>
 * </ul>
 */
@ProviderCapability({ Capability.COMMENT, Capability.SUB_COMMENT, Capability.PAGE_PAGING, Capability.SYNC_SUPPORTED })
@ProviderMeta(platform = "wechat_video", feature = "comment", name = "视频号-系统接口")
@Slf4j
@Component("wechat_video_sy")
public class WechatVideoCommentCrawlerProvider implements CommentProvider {

    private static final HttpUtil httpUtil = HttpUtilProvider.apiClient();

    private static final String COMMENT_URL = "api/v1/wechat-channels/video/comments";
    private static final int PAGE_SIZE = 20;

    @Override
    public String providerKey() {
        return "wechat_video_sy";
    }

    @Override
    public CommonEntity<Comment> fetchComments(CommentCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String rawVideoId = StringUtils.defaultIfBlank(extra.get("videoId"), request.getTargetId());
        String pageUrl = StringUtils.defaultIfBlank(request.getFromUrl(),
                StringUtils.defaultIfBlank(extra.get("url"), request.getTargetId()));
        String videoId = WechatVideoIdResolver.resolveNumericVideoId(pageUrl, rawVideoId);
        String commentId = extra.get("commentId");
        String buffer = extra.get("buffer");

        if (StringUtils.isBlank(videoId)) {
            throw new CollectorException(
                    "视频号评论采集无法得到数字 videoId（链接不支持、视频不存在或互动量解析失败）");
        }
        log.info("[wechat-video-sy] 视频评论采集: videoId={} commentId={} buffer={} url={}",
                videoId, commentId, buffer, pageUrl);

        // 修 R8：video_id/comment_id 来自调用方 extra，必须 URL 编码后再拼 query
        // （last_buffer 原本就已编码，保持同一个编码器）
        String base = SyConstants.getBaseUrl() + COMMENT_URL + "?video_id=" + URLCodeUtil.getURLEncode(videoId);
        // 只发一次请求：重试归管线 RetryStage（providers[].max_retry 来自任务所用平台功能配置，
        // 且每次重试重新过 RateLimitStage 领令牌），原 RETRY=3 的内层重试会绕开令牌桶、白耗 DPS。
        try {
            String apiUrl = base;
            if (StringUtils.isNotBlank(buffer)) {
                apiUrl += "&last_buffer=" + URLCodeUtil.getURLEncode(buffer);
            }
            if (StringUtils.isNotBlank(commentId)) {
                apiUrl += "&comment_id=" + URLCodeUtil.getURLEncode(commentId);
            }
            String body = httpUtil.getString(apiUrl, ProviderHeaders.syHeaders(), false);
            Integer code = CommonTools.stringToInteger(CommonParser.getJsonPathOne(body, "$.code"));
            if (code == 200) {
                List<String> commentStrList = CommonParser.getJsonPathMany(body, "$.data.comments");
                String nextBuffer = CommonParser.getJsonPathOne(body, "$.data.last_buffer");
                String hasMoreStr = CommonParser.getJsonPathOne(body, "$.data.has_more");
                List<Comment> comments = new ArrayList<>();
                for (String commentStr : commentStrList) {
                    comments.add(Comment.buildFromWechatVideo(commentStr, commentId));
                }
                boolean hasMore = "true".equals(hasMoreStr)
                        || (comments.size() >= PAGE_SIZE && StringUtils.isNotBlank(nextBuffer));
                return CommonEntity.<Comment>builder()
                        .haseMore(hasMore)
                        .nextUrl(nextBuffer)
                        .status(CommonStatusEnum.STATUS_SUCCESS)
                        .dataList(comments)
                        .build();
            }
            log.warn("[wechat-video-sy] 获取视频评论失败: videoId={} code={} msg={}", videoId, code,
                    CommonParser.getJsonPathOne(body, "$.msg"));
            return CommonEntity.<Comment>builder()
                    .haseMore(false)
                    .status(CommonStatusEnum.STATUS_ERROR)
                    .msg("上游失败 code=" + code)
                    .build();
        } catch (Exception e) {
            log.warn("[wechat-video-sy] 获取视频评论失败: videoId={} error={}", videoId, e.getMessage());
            return CommonEntity.<Comment>builder()
                    .haseMore(false)
                    .status(CommonStatusEnum.STATUS_ERROR)
                    .msg(e.getMessage())
                    .build();
        }
    }
}
