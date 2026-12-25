package com.sysj.collector.domain.service;

import com.sysj.collector.core.provider.support.GolaxyCommentResponses;
import com.sysj.collector.core.provider.support.PlatformCursorKeys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link GolaxyStickyPagingPolicy}：软续采开关、预算耗尽、同游标解析。
 */
class GolaxyStickyPagingPolicyTest {

    private static final PlatformCursorKeys.PagingMode PAGE =
            new PlatformCursorKeys.PagingMode(PlatformCursorKeys.Type.PAGE_INCREMENT, "page");
    private static final PlatformCursorKeys.PagingMode CURSOR =
            new PlatformCursorKeys.PagingMode(PlatformCursorKeys.Type.CURSOR, "cursor");

    private static final String TRANSIENT = GolaxyCommentResponses.TRANSIENT_PREFIX + "上游失败 code=500";
    private static final String SY_TRANSIENT = "SY_TRANSIENT:上游失败: 请重试";

    @Test
    @DisplayName("autoPage + 瞬时 + 预算未满 → 可软续采（Golaxy / 尚亿）")
    void allowsStickyWhenBudgetRemains() {
        assertTrue(GolaxyStickyPagingPolicy.shouldSticky(true, TRANSIENT, 0, 3, 5, 10));
        assertTrue(GolaxyStickyPagingPolicy.shouldSticky(true, TRANSIENT, 2, 3, 5, 10));
        assertTrue(GolaxyStickyPagingPolicy.shouldSticky(true, SY_TRANSIENT, 0, 3, 5, 10));
    }

    @Test
    @DisplayName("预算耗尽 / 未开 autoPage / 非瞬时 → 不软续采")
    void rejectsWhenBudgetExhaustedOrNotTransient() {
        assertFalse(GolaxyStickyPagingPolicy.shouldSticky(true, TRANSIENT, 3, 3, 5, 10),
                "stickyRetryCount >= stickyMax");
        assertFalse(GolaxyStickyPagingPolicy.shouldSticky(false, TRANSIENT, 0, 3, 5, 10));
        assertFalse(GolaxyStickyPagingPolicy.shouldSticky(true, "普通失败", 0, 3, 5, 10));
        assertFalse(GolaxyStickyPagingPolicy.shouldSticky(true, TRANSIENT, 0, 0, 5, 10),
                "stickyMax<=0");
    }

    @Test
    @DisplayName("已达 maxPages 深度 → 不软续采（下一页会超限）")
    void rejectsAtMaxPages() {
        assertFalse(GolaxyStickyPagingPolicy.shouldSticky(true, TRANSIENT, 0, 3, 10, 10));
        assertTrue(GolaxyStickyPagingPolicy.shouldSticky(true, TRANSIENT, 0, 3, 9, 10));
    }

    @Test
    @DisplayName("页码平台软续采 cursor = 失败页页码")
    void pageStickyCursor() {
        assertEquals("1", GolaxyStickyPagingPolicy.stickyCursor(PAGE, 1, null));
        assertEquals("7", GolaxyStickyPagingPolicy.stickyCursor(PAGE, 7, "7"));
    }

    @Test
    @DisplayName("游标平台软续采保留请求游标；首页为 null")
    void cursorStickyCursor() {
        assertNull(GolaxyStickyPagingPolicy.stickyCursor(CURSOR, 1, null));
        assertEquals("c3", GolaxyStickyPagingPolicy.stickyCursor(CURSOR, 1, "c3"));
        assertNull(GolaxyStickyPagingPolicy.stickyCursor(CURSOR, 1, "  "));
    }
}
