package com.sysj.collector.core.provider.support;

import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.CommonStatusEnum;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SyTikHubResponsesTest {

    @Test
    @DisplayName("is_end / data.cursor.is_end 取反为 hasMore")
    void hasMoreRespectsIsEndIncludingNestedCursor() {
        assertFalse(SyTikHubResponses.hasMore("{\"data\":{\"is_end\":true}}"));
        assertTrue(SyTikHubResponses.hasMore("{\"data\":{\"is_end\":false}}"));
        assertFalse(SyTikHubResponses.hasMore(
                "{\"data\":{\"cursor\":{\"is_end\":true,\"pagination_reply\":{\"next_offset\":\"CAE\"}}}}"));
        assertTrue(SyTikHubResponses.hasMore(
                "{\"data\":{\"cursor\":{\"is_end\":false,\"pagination_reply\":{\"next_offset\":\"CAE\"}}}}"));
    }

    @Test
    @DisplayName("firstText / cursor 跳过对象型 JSON 节点")
    void firstTextSkipsObjectNodes() {
        String body = "{\"data\":{\"cursor\":{\"is_end\":false,\"pagination_reply\":"
                + "{\"next_offset\":\"CAEiAggC\"}},\"max_cursor\":\"12345\"}}";
        // $.data.cursor 是对象，应跳过；落到 pagination_reply.next_offset
        assertEquals("CAEiAggC", SyTikHubResponses.cursor(body));
        assertFalse(SyTikHubResponses.isScalarText("{\"a\":1}"));
        assertFalse(SyTikHubResponses.isScalarText("[1,2]"));
        assertTrue(SyTikHubResponses.isScalarText("CAEiAggC"));
    }

    @Test
    @DisplayName("biliCommentHasMore / biliCommentNextOffset")
    void biliCommentPagingHelpers() {
        String moreBody = "{\"code\":200,\"data\":{\"cursor\":{\"is_end\":false,"
                + "\"pagination_reply\":{\"next_offset\":\"CAEiAggC\"}},\"replies\":[{}]}}";
        String endBody = "{\"code\":200,\"data\":{\"cursor\":{\"is_end\":true,"
                + "\"pagination_reply\":{\"next_offset\":\"CAEiAggC\"}},\"replies\":[]}}";
        assertTrue(SyTikHubResponses.biliCommentHasMore(moreBody));
        assertEquals("CAEiAggC", SyTikHubResponses.biliCommentNextOffset(moreBody));
        assertFalse(SyTikHubResponses.biliCommentHasMore(endBody));
    }

    @Test
    @DisplayName("douyinMaxCursor 优先 max_cursor")
    void douyinMaxCursorPrefersMaxCursor() {
        String body = "{\"data\":{\"cursor\":\"wrong\",\"max_cursor\":\"9876543210\",\"has_more\":1}}";
        assertEquals("9876543210", SyTikHubResponses.douyinMaxCursor(body));
    }

    @Test
    @DisplayName("pcursorHasMore 识别 no_more 哨兵")
    void pcursorHasMoreSentinel() {
        assertTrue(SyTikHubResponses.pcursorHasMore("abc123"));
        assertFalse(SyTikHubResponses.pcursorHasMore("no_more"));
        assertFalse(SyTikHubResponses.pcursorHasMore(""));
        assertFalse(SyTikHubResponses.pcursorHasMore(null));
    }

    @Test
    @DisplayName("hasMoreFlag：有字段返回 Boolean，缺失返回 null")
    void hasMoreFlagDistinguishesMissing() {
        assertEquals(Boolean.TRUE, SyTikHubResponses.hasMoreFlag("{\"data\":{\"has_more\":true}}"));
        assertEquals(Boolean.FALSE, SyTikHubResponses.hasMoreFlag("{\"data\":{\"has_more\":0}}"));
        assertNull(SyTikHubResponses.hasMoreFlag("{\"data\":{\"cursor\":\"x\"}}"));
    }

    @Test
    @DisplayName("mapList 在 is_end=false 且有嵌套 next_offset 时可解析 more/next")
    void mapListWithBiliNestedCursor() {
        String body = "{\"code\":200,\"data\":{\"cursor\":{\"is_end\":false,"
                + "\"pagination_reply\":{\"next_offset\":\"NEXT_OFF\"}},"
                + "\"replies\":[{\"rpid\":1}]}}";
        CommonEntity<String> entity = SyTikHubResponses.mapList(body, s -> s, "$.data.replies");
        assertEquals(CommonStatusEnum.STATUS_SUCCESS, entity.getStatus());
        assertTrue(Boolean.TRUE.equals(entity.getHaseMore()));
        assertEquals("NEXT_OFF", entity.getNextUrl());
        assertEquals(1, entity.getDataList().size());
    }

    @Test
    @DisplayName("mapList：code=500 → SY_TRANSIENT；空列表假 hasMore 收敛")
    void mapListTransientAndEmptyClamp() {
        CommonEntity<String> fail = SyTikHubResponses.mapList(
                "{\"code\":500,\"message\":\"请重试\"}", s -> s, "$.data.replies");
        assertEquals(CommonStatusEnum.STATUS_ERROR, fail.getStatus());
        assertTrue(fail.getMsg().contains(UpstreamTransient.SY_PREFIX));

        String emptyMore = "{\"code\":200,\"data\":{\"has_more\":true,\"replies\":[],\"cursor\":\"c2\"}}";
        CommonEntity<String> empty = SyTikHubResponses.mapList(emptyMore, s -> s, "$.data.replies");
        assertEquals(CommonStatusEnum.STATUS_SUCCESS, empty.getStatus());
        assertFalse(Boolean.TRUE.equals(empty.getHaseMore()));
        assertNull(empty.getNextUrl());
    }
}
