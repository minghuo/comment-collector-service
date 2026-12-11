package com.sysj.collector.core.provider.xhs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class XhsSyCommentProviderTest {

    @Test
    @DisplayName("encode/decodePaging 往返：cursor||index||pageArea")
    void encodeDecodeRoundTrip() {
        String packed = XhsSyCommentProvider.encodePaging("cur123", "5", "FOLDED");
        assertEquals("cur123||5||FOLDED", packed);
        String[] parts = XhsSyCommentProvider.decodePaging(Map.of("cursor", packed));
        assertArrayEquals(new String[]{"cur123", "5", "FOLDED"}, parts);
    }

    @Test
    @DisplayName("decodePaging：无分隔符时回退 extra.index / pageArea")
    void decodePlainCursorUsesExtraFields() {
        String[] parts = XhsSyCommentProvider.decodePaging(Map.of(
                "cursor", "onlyCursor",
                "index", "3",
                "pageArea", "UNFOLDED"));
        assertArrayEquals(new String[]{"onlyCursor", "3", "UNFOLDED"}, parts);
    }

    @Test
    @DisplayName("decodePaging：缺省 index/pageArea")
    void decodeDefaults() {
        String[] parts = XhsSyCommentProvider.decodePaging(Map.of());
        assertArrayEquals(new String[]{"", "0", "UNFOLDED"}, parts);
    }
}
