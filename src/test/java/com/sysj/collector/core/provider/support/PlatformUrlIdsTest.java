package com.sysj.collector.core.provider.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link PlatformUrlIds}：长链 mid 与快手 fw/photo 兜底（不打真实短链网络）。
 */
class PlatformUrlIdsTest {

    @Test
    void douyinFromLongVideoUrl() {
        assertEquals("7301234567890123456",
                PlatformUrlIds.douyin(null, "https://www.douyin.com/video/7301234567890123456"));
        assertEquals("7301234567890123456",
                PlatformUrlIds.douyin("7301234567890123456", "https://ignored"));
    }

    @Test
    void douyinFromIesShareLanding() {
        assertEquals("7705801716419161535",
                PlatformUrlIds.douyin(null,
                        "https://www.iesdouyin.com/share/video/7705801716419161535/?from_ssr=1"));
    }

    @Test
    void kuaishouFromShortVideoAndFwPhoto() {
        assertEquals("3xthsc5x7shit4w",
                PlatformUrlIds.kuaishou(null, "https://www.kuaishou.com/short-video/3xthsc5x7shit4w"));
        assertEquals("3x3yh3yqj24ivhc",
                PlatformUrlIds.kuaishou(null,
                        "https://v.m.chenzhongtech.com/fw/photo/3x3yh3yqj24ivhc?photoId=3x3yh3yqj24ivhc"));
        assertTrue(PlatformUrlIds.isKuaishouContentUrl(
                "https://v.m.chenzhongtech.com/fw/photo/3x3yh3yqj24ivhc"));
        assertFalse(PlatformUrlIds.isKuaishouContentUrl("https://v.kuaishou.com/KvT1kUEx"));
    }

    @Test
    void xhsFromExploreUrl() {
        assertEquals("644899200000000007038c22",
                PlatformUrlIds.xhs(null, "https://www.xiaohongshu.com/explore/644899200000000007038c22"));
        assertNull(PlatformUrlIds.xhs(null, "https://www.baidu.com/"));
    }
}
