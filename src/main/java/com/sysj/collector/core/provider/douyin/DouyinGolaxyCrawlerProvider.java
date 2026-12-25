package com.sysj.collector.core.provider.douyin;

import com.bewilder.tools.CommonTools;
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
 * 抖音 - 中科天玑接口供应商。
 *
 * <p>Bean 名称 = {@code douyin_golaxy}。
 *
 * <p>实现对照 {@code auto-task-web} 的 {@code DyCrawler}：
 * 页码型翻页，字段解析走 {@link Comment#buildFromGolaxy(String)}；
 * 上游瞬时失败语义见 {@link GolaxyCommentResponses}。
 *
 * <h3>入参（{@code request.extra}）</h3>
 * <ul>
 *   <li>{@code mid} —— 视频 id；为空时从链接解析（含 {@code v.douyin.com} 短链展开）</li>
 *   <li>{@code page} —— 页码，从 1 开始（默认 1）</li>
 *   <li>{@code commentId} —— 父评论 id，传了则采子评论</li>
 * </ul>
 */
@ProviderCapability({ Capability.COMMENT, Capability.SUB_COMMENT, Capability.PAGE_PAGING, Capability.SYNC_SUPPORTED })
@ProviderMeta(platform = "douyin", feature = "comment", name = "抖音-中科天玑接口")
@Slf4j
@Component("douyin_golaxy")
public class DouyinGolaxyCrawlerProvider implements CommentProvider {

    private static final HttpUtil httpUtil = HttpUtilProvider.apiClient();

    @Override
    public String providerKey() {
        return "douyin_golaxy";
    }

    @Override
    public CommonEntity<Comment> fetchComments(CommentCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String mid = resolveDyMid(extra.get("mid"), request.getFromUrl(), request.getTargetId());
        String commentId = extra.get("commentId");
        int page = Math.max(1, CommonTools.stringToInteger(StringUtils.defaultIfBlank(extra.get("page"), "1")));
        log.info("[dy-golaxy] 采集开始: mid={} commentId={} page={}", mid, commentId, page);

        if (StringUtils.isBlank(mid)) {
            return CommonEntity.<Comment>builder().haseMore(false)
                    .status(CommonStatusEnum.STATUS_PARAM).build();
        }
        String apiUrl;
        if (StringUtils.isNotBlank(commentId)) {
            apiUrl = String.format("%s/reply/douyin?apiKey=%s&video_id=%s&comment_id=%s&page=%s",
                    GolaxyConstants.COMMENT_BASE_URL, GolaxyConstants.COMMENT_API_KEY,
                    ProviderUrls.encodeParam(mid), ProviderUrls.encodeParam(commentId), page);
        } else {
            apiUrl = String.format("%s/douyin?apiKey=%s&video_id=%s&page=%s",
                    GolaxyConstants.COMMENT_BASE_URL, GolaxyConstants.COMMENT_API_KEY,
                    ProviderUrls.encodeParam(mid), page);
        }
        return fetch(apiUrl, page);
    }

    /**
     * 统一的取数 + 解析逻辑（主评论与子评论共用，仅 URL 不同）。
     *
     * <p><b>只发一次请求</b>：重试归管线 {@code RetryStage}。
     */
    private CommonEntity<Comment> fetch(String apiUrl, int page) {
        try {
            String body = httpUtil.getString(apiUrl, false);
            CommonEntity<Comment> entity = GolaxyCommentResponses.parse(
                    body, Comment::buildFromGolaxy, GolaxyCommentResponses.NextMode.PAGE, page);
            if (entity.getStatus() != CommonStatusEnum.STATUS_SUCCESS) {
                log.warn("{} {}", providerKey(), entity.getMsg());
            }
            return entity;
        } catch (Exception e) {
            log.warn("[dy-golaxy] 请求失败: {}", e.getMessage());
            return GolaxyCommentResponses.transientFail("请求异常: " + e.getMessage());
        }
    }

    private static String resolveDyMid(String explicitMid, String fromUrl, String targetId) {
        String id = PlatformUrlIds.douyin(explicitMid, fromUrl, targetId);
        return StringUtils.isNotBlank(id)
                ? id
                : ProviderUrls.resolveMid(explicitMid, fromUrl, targetId);
    }
}
