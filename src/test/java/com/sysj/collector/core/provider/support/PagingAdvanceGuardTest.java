package com.sysj.collector.core.provider.support;

import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.CommonStatusEnum;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PagingAdvanceGuardTest {

    @Test
    @DisplayName("允许继续：有数据 + 上游 more + 游标前进")
    void allowWhenAdvanced() {
        assertTrue(PagingAdvanceGuard.allowContinue(true, "c2", "c1", true));
        assertTrue(PagingAdvanceGuard.allowContinue(true, "c1", "", true));
    }

    @Test
    @DisplayName("拒绝：无数据 / 游标未前进 / 无 next")
    void rejectStaleOrEmpty() {
        assertFalse(PagingAdvanceGuard.allowContinue(true, "c1", "c1", true));
        assertFalse(PagingAdvanceGuard.allowContinue(true, "c2", "c1", false));
        assertFalse(PagingAdvanceGuard.allowContinue(false, "c2", "c1", true));
        assertFalse(PagingAdvanceGuard.allowContinue(true, null, "c1", true));
    }

    @Test
    @DisplayName("clampEmptyOrBlankNext 就地收敛")
    void clamp() {
        CommonEntity<String> empty = CommonEntity.<String>builder()
                .status(CommonStatusEnum.STATUS_SUCCESS)
                .haseMore(true)
                .nextUrl("x")
                .dataList(List.of())
                .build();
        PagingAdvanceGuard.clampEmptyOrBlankNext(empty);
        assertFalse(Boolean.TRUE.equals(empty.getHaseMore()));
        assertNull(empty.getNextUrl());

        CommonEntity<String> blankNext = CommonEntity.<String>builder()
                .status(CommonStatusEnum.STATUS_SUCCESS)
                .haseMore(true)
                .nextUrl(" ")
                .dataList(List.of("a"))
                .build();
        PagingAdvanceGuard.clampEmptyOrBlankNext(blankNext);
        assertFalse(Boolean.TRUE.equals(blankNext.getHaseMore()));
    }
}
