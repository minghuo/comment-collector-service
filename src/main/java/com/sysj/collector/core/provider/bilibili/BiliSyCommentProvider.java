package com.sysj.collector.core.provider.bilibili;

import com.sysj.collector.constants.SyTikHubPaths;
import com.sysj.collector.core.provider.Capability;
import com.sysj.collector.core.provider.CommentProvider;
import com.sysj.collector.core.provider.ProviderCapability;
import com.sysj.collector.core.provider.ProviderMeta;
import com.sysj.collector.core.provider.support.ProviderUrls;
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

@ProviderCapability({Capability.COMMENT, Capability.SUB_COMMENT, Capability.CURSOR_PAGING, Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "bilibili", feature = "comment", name = "B站-尚亿通用接口",
        featureName = "B站评论采集", ratePerSecond = 1.0, maxRetry = 2, priority = 40)
@Slf4j
@Component("bilibili_sy")
public class BiliSyCommentProvider implements CommentProvider {

    public static final String PROVIDER_KEY = "bilibili_sy";

    private static final Pattern BV = Pattern.compile("(BV[0-9A-Za-z]+)");
    private static final Pattern AV = Pattern.compile("(?:av|aid=|/video/av)(\\d+)", Pattern.CASE_INSENSITIVE);

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<Comment> fetchComments(CommentCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String bvId = StringUtils.firstNonBlank(extra.get("bvId"), extra.get("bvid"), extractBv(request));
        String avId = StringUtils.firstNonBlank(extra.get("avId"), extra.get("aid"), extractAv(request));
        if (StringUtils.isBlank(bvId) && StringUtils.isBlank(avId)) {
            String mid = StringUtils.firstNonBlank(extra.get("mid"), request.getTargetId());
            if (StringUtils.isNotBlank(mid) && mid.startsWith("BV")) {
                bvId = mid;
            } else if (StringUtils.isNotBlank(mid) && mid.matches("\\d+")) {
                avId = mid;
            }
        }
        if (StringUtils.isBlank(bvId) && StringUtils.isBlank(avId)) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少 B站 bv_id / av_id");
        }
        String commentId = StringUtils.trimToNull(extra.get("commentId"));
        // 首页不传 next_offset（空白/"0"），走上游默认 1；续页原样回传 opaque offset
        String cursor = StringUtils.trimToNull(extra.get("cursor"));
        if ("0".equals(cursor)) {
            cursor = null;
        }
        Map<String, String> query = SyTikHubResponses.query();
        SyTikHubResponses.putIfPresent(query, "bv_id", bvId);
        SyTikHubResponses.putIfPresent(query, "av_id", avId);
        SyTikHubResponses.putIfPresent(query, "next_offset", cursor);
        String path;
        if (commentId != null) {
            path = SyTikHubPaths.BILI_REPLY_DETAIL;
            SyTikHubResponses.putIfPresent(query, "root", commentId);
            SyTikHubResponses.putIfPresent(query, "ps", StringUtils.defaultIfBlank(extra.get("count"), "20"));
        } else {
            path = SyTikHubPaths.BILI_COMMENTS;
            SyTikHubResponses.putIfPresent(query, "mode", StringUtils.defaultIfBlank(extra.get("mode"), "3"));
        }
        log.info("[bili-sy] comment bv={} av={} commentId={} cursor={}", bvId, avId, commentId, cursor);
        try {
            String body = SyCommonClient.get(path, query);
            CommonEntity<Comment> entity = SyTikHubResponses.mapList(body,
                    Comment::buildFromBiliLocal,
                    "$.data.replies", "$.data.data.replies", "$.replies", "$.data.comments");
            if (entity.getStatus() != CommonStatusEnum.STATUS_SUCCESS) {
                return entity;
            }
            // data.cursor 是对象：通用 mapList 读不到 is_end / pagination_reply.next_offset
            boolean pageHadItems = entity.getDataList() != null && !entity.getDataList().isEmpty();
            boolean more = pageHadItems && SyTikHubResponses.biliCommentHasMore(body);
            String next = SyTikHubResponses.biliCommentNextOffset(body);
            if (more && StringUtils.isNotBlank(next) && !StringUtils.equals(next, cursor)) {
                entity.setHaseMore(true);
                entity.setNextUrl(next);
            } else {
                entity.setHaseMore(false);
                entity.setNextUrl(null);
            }
            return entity;
        } catch (Exception e) {
            log.warn("[bili-sy] failed: {}", e.getMessage());
            return SyTikHubResponses.transientFail(e.getMessage());
        }
    }

    private static String extractBv(CommentCollectRequest request) {
        for (String c : new String[]{request.getFromUrl(), request.getTargetId()}) {
            if (StringUtils.isBlank(c)) continue;
            Matcher m = BV.matcher(c);
            if (m.find()) return m.group(1);
        }
        return null;
    }

    private static String extractAv(CommentCollectRequest request) {
        for (String c : new String[]{request.getFromUrl(), request.getTargetId()}) {
            if (StringUtils.isBlank(c)) continue;
            Matcher m = AV.matcher(c);
            if (m.find()) return m.group(1);
        }
        String seg = ProviderUrls.lastPathSegment(request.getFromUrl());
        return seg != null && seg.matches("\\d+") ? seg : null;
    }
}
