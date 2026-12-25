package com.sysj.collector.core.provider.support;

import cn.hutool.core.collection.CollUtil;
import com.bewilder.parser.CommonParser;
import com.bewilder.tools.CommonTools;
import com.sysj.collector.model.Comment;
import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.CommonStatusEnum;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * 中科天玑（Golaxy）评论响应解析（五平台共用）。
 *
 * <p>瞬时失败（空包 / 无 {@code comments} / {@code code=500} / message 含「请重试」）统一打上
 * {@link UpstreamTransient#GOLAXY_PREFIX}，供任务层软续采与熔断排除识别；其它非 200 业务码仍返回
 * {@code STATUS_ERROR} 但不带该前缀（可管线重试，但不触发同游标软续采）。
 *
 * <p>假 hasMore：本页 0 条评论时强制结束，避免空转续采。
 */
public final class GolaxyCommentResponses {

    /** 同 {@link UpstreamTransient#GOLAXY_PREFIX}（兼容既有引用）。 */
    public static final String TRANSIENT_PREFIX = UpstreamTransient.GOLAXY_PREFIX;

    /** 下一页游标组装方式。 */
    public enum NextMode {
        /** 读 {@code $.cursor} */
        CURSOR,
        /** 页码 +1 */
        PAGE
    }

    private GolaxyCommentResponses() {
    }

    public static boolean isTransientMessage(String message) {
        return UpstreamTransient.isTransientMessage(message);
    }

    public static boolean isTransientFailure(Throwable error) {
        return UpstreamTransient.isTransientFailure(error);
    }

    /**
     * 解析 Golaxy 评论响应。
     *
     * @param body          上游 body（可空）
     * @param mapper        单条 JSON → Comment
     * @param nextMode      游标型 / 页码型
     * @param currentPage   页码型时的当前页（从 1 起）；游标型可传 1
     * @param requestCursor 本次请求所用游标（游标型；首页可空）；用于假 hasMore 收敛
     */
    public static CommonEntity<Comment> parse(String body,
                                              Function<String, Comment> mapper,
                                              NextMode nextMode,
                                              int currentPage,
                                              String requestCursor) {
        if (StringUtils.isBlank(body) || !body.contains("comments")) {
            return transientFail("响应不含 comments 字段");
        }
        String upstreamCodeStr = CommonParser.getJsonPathOne(body, "$.code");
        if (StringUtils.isNotBlank(upstreamCodeStr)) {
            Integer upstreamCode = CommonTools.stringToInteger(upstreamCodeStr);
            if (upstreamCode != null && upstreamCode != 200) {
                String message = CommonParser.getJsonPathOne(body, "$.message");
                String detail = "上游失败 code=" + upstreamCode
                        + (StringUtils.isBlank(message) ? "" : " " + message);
                if (UpstreamTransient.isTransientUpstreamCode(upstreamCode, message)) {
                    return transientFail(detail);
                }
                return failed(detail);
            }
        }
        boolean hasMore = "1".equals(CommonParser.getJsonPathOne(body, "$.has_more"));
        Integer total = CommonTools.stringToInteger(CommonParser.getJsonPathOne(body, "$.total"));
        Integer totalPage = total == null ? null : CommonTools.totalPage(total, 20);
        List<String> commentStrList = CommonParser.getJsonPathMany(body, "$.comments");
        List<Comment> comments = new ArrayList<>();
        if (CollUtil.isNotEmpty(commentStrList) && mapper != null) {
            for (String commentStr : commentStrList) {
                Comment c = mapper.apply(commentStr);
                if (c != null) {
                    comments.add(c);
                }
            }
        }
        String nextUrl = null;
        if (hasMore) {
            if (nextMode == NextMode.PAGE) {
                nextUrl = String.valueOf(Math.max(1, currentPage) + 1);
            } else {
                nextUrl = CommonParser.getJsonPathOne(body, "$.cursor");
            }
        }
        // 假 hasMore：无数据，或游标型 next 空白/未前进
        if (hasMore) {
            if (comments.isEmpty()) {
                hasMore = false;
                nextUrl = null;
            } else if (nextMode == NextMode.CURSOR) {
                if (StringUtils.isBlank(nextUrl)
                        || StringUtils.equals(nextUrl, StringUtils.defaultString(requestCursor))) {
                    hasMore = false;
                    nextUrl = null;
                }
            }
        }
        return CommonEntity.<Comment>builder()
                .haseMore(hasMore)
                .nextUrl(nextUrl)
                .totalPage(totalPage)
                .status(CommonStatusEnum.STATUS_SUCCESS)
                .dataList(comments)
                .build();
    }

    /** 兼容旧调用：无请求游标。 */
    public static CommonEntity<Comment> parse(String body,
                                              Function<String, Comment> mapper,
                                              NextMode nextMode,
                                              int currentPage) {
        return parse(body, mapper, nextMode, currentPage, null);
    }

    static boolean isTransientUpstream(Integer code, String message) {
        return UpstreamTransient.isTransientUpstreamCode(code, message);
    }

    public static CommonEntity<Comment> transientFail(String detail) {
        return failed(UpstreamTransient.GOLAXY_PREFIX + detail);
    }

    static CommonEntity<Comment> failed(String message) {
        return CommonEntity.<Comment>builder()
                .haseMore(false)
                .status(CommonStatusEnum.STATUS_ERROR)
                .msg(message)
                .build();
    }
}
