package com.sysj.collector.core.provider.support;

import com.sysj.collector.exception.ProviderInvocationException;
import com.sysj.collector.model.Comment;
import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.CommonStatusEnum;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link GolaxyCommentResponses}：瞬时 500/空包前缀、成功解析、非瞬时业务码。
 */
class GolaxyCommentResponsesTest {

    @Test
    @DisplayName("空包 / 无 comments → GOLAXY_TRANSIENT")
    void blankOrMissingCommentsIsTransient() {
        CommonEntity<Comment> blank = GolaxyCommentResponses.parse(
                "", Comment::buildFromGolaxy, GolaxyCommentResponses.NextMode.PAGE, 1);
        assertEquals(CommonStatusEnum.STATUS_ERROR, blank.getStatus());
        assertTrue(GolaxyCommentResponses.isTransientMessage(blank.getMsg()));

        CommonEntity<Comment> noField = GolaxyCommentResponses.parse(
                "{\"code\":500,\"message\":\"获取评论信息失败, 请重试\"}",
                Comment::buildFromGolaxy, GolaxyCommentResponses.NextMode.CURSOR, 1);
        assertTrue(GolaxyCommentResponses.isTransientMessage(noField.getMsg()));
    }

    @Test
    @DisplayName("code=500 且含 comments → GOLAXY_TRANSIENT")
    void code500WithCommentsFieldIsTransient() {
        String body = "{\"code\":500,\"message\":\"获取评论信息失败, 请重试\",\"comments\":[],\"has_more\":0}";
        CommonEntity<Comment> entity = GolaxyCommentResponses.parse(
                body, Comment::buildFromGolaxy, GolaxyCommentResponses.NextMode.PAGE, 3);
        assertEquals(CommonStatusEnum.STATUS_ERROR, entity.getStatus());
        assertTrue(entity.getMsg().startsWith(GolaxyCommentResponses.TRANSIENT_PREFIX));
        assertTrue(entity.getMsg().contains("code=500"));
    }

    @Test
    @DisplayName("message 含请重试 → 瞬时")
    void retryMessageIsTransient() {
        assertTrue(GolaxyCommentResponses.isTransientUpstream(503, "请重试"));
        assertTrue(GolaxyCommentResponses.isTransientUpstream(500, "x"));
        assertFalse(GolaxyCommentResponses.isTransientUpstream(400, "参数错误"));
    }

    @Test
    @DisplayName("其它非 200 业务码 → STATUS_ERROR 但不带瞬时前缀")
    void otherBusinessCodeNotStickyMarked() {
        String body = "{\"code\":403,\"message\":\"无权访问\",\"comments\":[]}";
        CommonEntity<Comment> entity = GolaxyCommentResponses.parse(
                body, Comment::buildFromGolaxy, GolaxyCommentResponses.NextMode.CURSOR, 1);
        assertEquals(CommonStatusEnum.STATUS_ERROR, entity.getStatus());
        assertFalse(GolaxyCommentResponses.isTransientMessage(entity.getMsg()));
        assertTrue(entity.getMsg().contains("code=403"));
    }

    @Test
    @DisplayName("code=200 页码型：解析评论与 nextUrl=page+1")
    void successPageMode() {
        String body = """
                {"code":200,"has_more":1,"total":40,"comments":[
                  {"comment_id":"c1","author_id":"u1","author_name":"n","content":"hi",
                   "publish_time":1700000000000,"likes_count":1,"comments_count":0}
                ]}
                """;
        CommonEntity<Comment> entity = GolaxyCommentResponses.parse(
                body, Comment::buildFromGolaxy, GolaxyCommentResponses.NextMode.PAGE, 2);
        assertEquals(CommonStatusEnum.STATUS_SUCCESS, entity.getStatus());
        assertTrue(Boolean.TRUE.equals(entity.getHaseMore()));
        assertEquals("3", entity.getNextUrl());
        assertEquals(1, entity.getDataList().size());
        assertEquals("c1", entity.getDataList().get(0).getCommentId());
    }

    @Test
    @DisplayName("code=200 游标型有数据：nextUrl=cursor")
    void successCursorMode() {
        String body = """
                {"code":200,"has_more":1,"cursor":"next-c","comments":[
                  {"comment_id":"c1","author_id":"u1","content":"x","publish_time":1}
                ]}
                """;
        CommonEntity<Comment> entity = GolaxyCommentResponses.parse(
                body, Comment::buildFromGolaxy, GolaxyCommentResponses.NextMode.CURSOR, 1, null);
        assertEquals(CommonStatusEnum.STATUS_SUCCESS, entity.getStatus());
        assertEquals("next-c", entity.getNextUrl());
        assertTrue(Boolean.TRUE.equals(entity.getHaseMore()));
    }

    @Test
    @DisplayName("假 hasMore：空 comments 或游标未前进 → 强制结束")
    void falseHasMoreClamped() {
        String empty = "{\"code\":200,\"has_more\":1,\"cursor\":\"next-c\",\"comments\":[]}";
        CommonEntity<Comment> e1 = GolaxyCommentResponses.parse(
                empty, Comment::buildFromGolaxy, GolaxyCommentResponses.NextMode.CURSOR, 1);
        assertFalse(Boolean.TRUE.equals(e1.getHaseMore()));
        assertNull(e1.getNextUrl());

        String same = """
                {"code":200,"has_more":1,"cursor":"c1","comments":[
                  {"comment_id":"c1","author_id":"u1","content":"x","publish_time":1}
                ]}
                """;
        CommonEntity<Comment> e2 = GolaxyCommentResponses.parse(
                same, Comment::buildFromGolaxy, GolaxyCommentResponses.NextMode.CURSOR, 1, "c1");
        assertFalse(Boolean.TRUE.equals(e2.getHaseMore()));
        assertNull(e2.getNextUrl());
    }

    @Test
    @DisplayName("has_more=0 时 nextUrl 为空")
    void noMoreClearsNext() {
        String body = "{\"code\":200,\"has_more\":0,\"cursor\":\"x\",\"comments\":[]}";
        CommonEntity<Comment> entity = GolaxyCommentResponses.parse(
                body, Comment::buildFromGolaxy, GolaxyCommentResponses.NextMode.CURSOR, 1);
        assertFalse(Boolean.TRUE.equals(entity.getHaseMore()));
        assertNull(entity.getNextUrl());
    }

    @Test
    @DisplayName("异常链识别瞬时前缀")
    void transientFailureOnExceptionChain() {
        ProviderInvocationException leaf = new ProviderInvocationException(
                "douyin_golaxy", "返回失败状态: STATUS_ERROR / "
                + GolaxyCommentResponses.TRANSIENT_PREFIX + "上游失败 code=500");
        RuntimeException wrapped = new RuntimeException("wrap", leaf);
        assertTrue(GolaxyCommentResponses.isTransientFailure(wrapped));
        assertFalse(GolaxyCommentResponses.isTransientFailure(
                new ProviderInvocationException("x", "STATUS_PARAM")));
        assertFalse(GolaxyCommentResponses.isTransientFailure(null));
    }
}
