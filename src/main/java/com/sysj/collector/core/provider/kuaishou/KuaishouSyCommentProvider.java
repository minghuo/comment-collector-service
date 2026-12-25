package com.sysj.collector.core.provider.kuaishou;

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
 * 快手评论 - 尚亿通用代理。翻页靠 {@code pcursor}；结束哨兵为 {@code no_more}。
 */
@ProviderCapability({Capability.COMMENT, Capability.SUB_COMMENT, Capability.CURSOR_PAGING, Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "kuaishou", feature = "comment", name = "快手-尚亿通用接口",
        featureName = "快手评论采集", ratePerSecond = 1.0, maxRetry = 2, priority = 40)
@Slf4j
@Component("kuaishou_sy")
public class KuaishouSyCommentProvider implements CommentProvider {

    public static final String PROVIDER_KEY = "kuaishou_sy";

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<Comment> fetchComments(CommentCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String photoId = PlatformUrlIds.kuaishou(extra.get("mid"), request.getFromUrl(), request.getTargetId());
        if (StringUtils.isBlank(photoId)) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少快手 photo_id");
        }
        String commentId = StringUtils.trimToNull(extra.get("commentId"));
        String cursor = StringUtils.defaultString(extra.get("cursor"));
        Map<String, String> query = SyTikHubResponses.query();
        SyTikHubResponses.putIfPresent(query, "photo_id", photoId);
        String path;
        if (commentId != null) {
            path = SyTikHubPaths.KUAISHOU_SUB_COMMENTS;
            SyTikHubResponses.putIfPresent(query, "root_comment_id", commentId);
            SyTikHubResponses.putIfPresent(query, "pcursor", cursor);
            SyTikHubResponses.putIfPresent(query, "count", StringUtils.defaultIfBlank(extra.get("count"), "20"));
        } else {
            path = SyTikHubPaths.KUAISHOU_COMMENTS;
            SyTikHubResponses.putIfPresent(query, "pcursor", cursor);
        }
        log.info("[ks-sy] comment photoId={} commentId={} cursor={}", photoId, commentId, cursor);
        try {
            String body = SyCommonClient.get(path, query);
            CommonEntity<Comment> entity = SyTikHubResponses.mapList(body,
                    raw -> Comment.buildFromKuaishouSy(raw, photoId, commentId),
                    "$.data.rootComments", "$.data.subComments", "$.data.comments",
                    "$.rootComments", "$.comments", "$.data.data.rootComments");
            if (entity.getStatus() != CommonStatusEnum.STATUS_SUCCESS) {
                return entity;
            }
            String pcursor = SyTikHubResponses.firstText(body,
                    "$.data.pcursor", "$.pcursor", "$.data.data.pcursor");
            boolean pageHadItems = entity.getDataList() != null && !entity.getDataList().isEmpty();
            boolean more = pageHadItems && SyTikHubResponses.pcursorHasMore(pcursor)
                    && !StringUtils.equals(pcursor, cursor);
            entity.setHaseMore(more);
            entity.setNextUrl(more ? pcursor : null);
            return entity;
        } catch (Exception e) {
            log.warn("[ks-sy] failed: {}", e.getMessage());
            return SyTikHubResponses.transientFail(e.getMessage());
        }
    }
}
