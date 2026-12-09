package com.sysj.collector.core.provider.kuaishou;

import cn.hutool.core.collection.CollUtil;
import com.bewilder.parser.CommonParser;
import com.bewilder.tools.CommonTools;
import com.sysj.collector.constants.GolaxyConstants;
import com.sysj.collector.core.provider.Capability;
import com.sysj.collector.core.provider.CommentProvider;
import com.sysj.collector.core.provider.ProviderCapability;
import com.sysj.collector.core.provider.ProviderMeta;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 快手 - 中科天玑供应商。
 *
 * <p>Bean 名称 = {@code kuaishou_golaxy}。
 *
 * <p>实现对照 {@code auto-task-web} 的 {@code KsCrawler}：
 * 主评论 {@code /kuaishou}、子评论 {@code /reply/kuaishou}，游标型翻页；
 * 字段解析走 {@link Comment#buildFromGolaxy(String)}。
 *
 * <h3>入参（{@code request.extra}）</h3>
 * <ul>
 *   <li>{@code mid} —— 视频 id；为空时从链接解析（含 {@code v.kuaishou.com} 短链展开）</li>
 *   <li>{@code cursor} —— 上一页返回的游标，首次不传</li>
 *   <li>{@code commentId} —— 父评论 id，传了则采子评论</li>
 * </ul>
 */
@ProviderCapability({ Capability.COMMENT, Capability.SUB_COMMENT, Capability.CURSOR_PAGING, Capability.SYNC_SUPPORTED })
@ProviderMeta(platform = "kuaishou", feature = "comment", name = "快手-中科天玑接口",
        featureName = "快手评论采集", ratePerSecond = 1.0, maxRetry = 3, priority = 10,
        maxConcurrency = 4, timeoutMs = 15000)
@Slf4j
@Component("kuaishou_golaxy")
public class KuaishouGolaxyCrawlerProvider implements CommentProvider {

    private static final HttpUtil httpUtil = HttpUtilProvider.apiClient();

    @Override
    public String providerKey() {
        return "kuaishou_golaxy";
    }

    @Override
    public CommonEntity<Comment> fetchComments(CommentCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String mid = resolveKsMid(extra.get("mid"), request.getFromUrl(), request.getTargetId());
        String commentId = extra.get("commentId");
        String cursor = StringUtils.defaultString(extra.get("cursor"));
        log.info("[ks-golaxy] 采集开始: mid={} commentId={} cursor={}", mid, commentId, cursor);

        if (StringUtils.isBlank(mid)) {
            return CommonEntity.<Comment>builder().haseMore(false)
                    .status(CommonStatusEnum.STATUS_PARAM).msg("无法解析快手 video_id").build();
        }
        // 修 R8：mid/commentId/cursor 必须 URL 编码后再拼 query
        String apiUrl;
        if (StringUtils.isNotBlank(commentId)) {
            apiUrl = String.format("%s/reply/kuaishou?apiKey=%s&video_id=%s&comment_id=%s&cursor=%s",
                    GolaxyConstants.COMMENT_BASE_URL, GolaxyConstants.COMMENT_API_KEY,
                    ProviderUrls.encodeParam(mid), ProviderUrls.encodeParam(commentId),
                    ProviderUrls.encodeParam(cursor));
        } else {
            apiUrl = String.format("%s/kuaishou?apiKey=%s&video_id=%s&cursor=%s",
                    GolaxyConstants.COMMENT_BASE_URL, GolaxyConstants.COMMENT_API_KEY,
                    ProviderUrls.encodeParam(mid), ProviderUrls.encodeParam(cursor));
        }
        return fetch(apiUrl);
    }

    private CommonEntity<Comment> fetch(String apiUrl) {
        try {
            String body = httpUtil.getString(apiUrl, false);
            if (StringUtils.isNotBlank(body) && body.contains("comments")) {
                String upstreamCodeStr = CommonParser.getJsonPathOne(body, "$.code");
                if (StringUtils.isNotBlank(upstreamCodeStr)) {
                    Integer upstreamCode = CommonTools.stringToInteger(upstreamCodeStr);
                    if (upstreamCode != null && upstreamCode != 200) {
                        String message = CommonParser.getJsonPathOne(body, "$.message");
                        log.warn("{} 上游返回失败: code={} message={}", providerKey(), upstreamCode, message);
                        return failed("上游失败 code=" + upstreamCode);
                    }
                }
                String nextCursor = CommonParser.getJsonPathOne(body, "$.cursor");
                boolean hasMore = "1".equals(CommonParser.getJsonPathOne(body, "$.has_more"));
                Integer totalPage = CommonTools.totalPage(
                        CommonTools.stringToInteger(CommonParser.getJsonPathOne(body, "$.total")), 20);
                List<String> commentStrList = CommonParser.getJsonPathMany(body, "$.comments");
                List<Comment> comments = new ArrayList<>();
                if (CollUtil.isNotEmpty(commentStrList)) {
                    for (String commentStr : commentStrList) {
                        comments.add(Comment.buildFromGolaxy(commentStr));
                    }
                }
                return CommonEntity.<Comment>builder()
                        .haseMore(hasMore)
                        .nextUrl(nextCursor)
                        .totalPage(totalPage)
                        .status(CommonStatusEnum.STATUS_SUCCESS)
                        .dataList(comments)
                        .build();
            }
            return failed("响应不含 comments 字段");
        } catch (Exception e) {
            log.warn("[ks-golaxy] 请求失败: {}", e.getMessage());
            return failed(e.getMessage());
        }
    }

    private static String resolveKsMid(String explicitMid, String fromUrl, String targetId) {
        String id = PlatformUrlIds.kuaishou(explicitMid, fromUrl, targetId);
        return StringUtils.isNotBlank(id) ? id : ProviderUrls.resolveMid(null, fromUrl, targetId);
    }

    private static CommonEntity<Comment> failed(String message) {
        return CommonEntity.<Comment>builder()
                .haseMore(false)
                .status(CommonStatusEnum.STATUS_ERROR)
                .msg(message)
                .build();
    }
}
