package com.sysj.collector.core.provider.wechat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class WechatVideoIdResolverTest {

    @Test
    void extractFinderPreviewShortId() {
        String url = "https://channels.weixin.qq.com/finder-preview/pages/sph?id=Ap1YLCL7Ii";
        assertEquals("Ap1YLCL7Ii", WechatVideoIdResolver.extractRawVideoId(url));
    }

    @Test
    void extractFeedEid() {
        String url = "https://channels.weixin.qq.com/web/pages/feed?eid=export/UzFfAgtgekIEAQAAAAAALyIS3nS27gAAAAstQy6ubaLX4KHWvLEZgBPEj4IMYQ1hMvWOzNPgMIqhthpXDAHS4ZCjLyFNDQwB";
        assertEquals(
                "export/UzFfAgtgekIEAQAAAAAALyIS3nS27gAAAAstQy6ubaLX4KHWvLEZgBPEj4IMYQ1hMvWOzNPgMIqhthpXDAHS4ZCjLyFNDQwB",
                WechatVideoIdResolver.extractRawVideoId(url));
    }

    @Test
    void extractWeixinExportDirectLink() {
        String url = "http://weixin.qq.com/export/UzFfBgAAxPyGcB9wGhHKk8zT4DCKj396ewUiyine7UpaX3D2Hw";
        assertEquals(
                "export/UzFfBgAAxPyGcB9wGhHKk8zT4DCKj396ewUiyine7UpaX3D2Hw",
                WechatVideoIdResolver.extractRawVideoId(url));
    }

    @Test
    void numericCandidateReturnedDirectly() {
        assertEquals("14305265330200975384",
                WechatVideoIdResolver.resolveNumericVideoId(
                        "https://channels.weixin.qq.com/finder-preview/pages/sph?id=Ap1YLCL7Ii",
                        "14305265330200975384"));
    }

    @Test
    void blankUrlWithoutNumericCandidateReturnsNullWithoutInteract() {
        // 无链接且候选非数字时无法换 mid（不发起互动量请求）
        assertNull(WechatVideoIdResolver.resolveNumericVideoId(null, "Ap1YLCL7Ii"));
    }
}
