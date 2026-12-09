package com.sysj.collector.core.router;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ShortLinkExpander}：短域判定与可注入的 Location 链展开。
 */
class ShortLinkExpanderTest {

    @Test
    void detectsKnownShortHosts() {
        assertTrue(ShortLinkExpander.isShortLink("https://v.douyin.com/Odf_u8DPclk/"));
        assertTrue(ShortLinkExpander.isShortLink("https://v.kuaishou.com/KvT1kUEx"));
        assertTrue(ShortLinkExpander.isShortLink("https://b23.tv/abcXYZ"));
        assertTrue(ShortLinkExpander.isShortLink("http://xhslink.com/a/xxx"));
        assertTrue(ShortLinkExpander.isShortLink("https://t.cn/A6abc"));
        assertFalse(ShortLinkExpander.isShortLink("https://www.douyin.com/video/123"));
        assertFalse(ShortLinkExpander.isShortLink("https://www.kuaishou.com/short-video/3xabc"));
        assertFalse(ShortLinkExpander.isShortLink(null));
    }

    @Test
    void expandsDouyinShortLinkViaInjectedFetcher() {
        String shortUrl = "https://v.douyin.com/Odf_u8DPclk/";
        String landing = "https://www.iesdouyin.com/share/video/7705801716419161535/";
        assertEquals(landing, ShortLinkExpander.expand(shortUrl, url -> {
            assertEquals(shortUrl, url);
            return landing;
        }));
    }

    @Test
    void expandsKuaishouShortLinkToFwPhoto() {
        String shortUrl = "https://v.kuaishou.com/KvT1kUEx";
        String landing = "https://v.m.chenzhongtech.com/fw/photo/3x3yh3yqj24ivhc?photoId=3x3yh3yqj24ivhc";
        assertEquals(landing, ShortLinkExpander.expand(shortUrl, url -> landing));
    }

    @Test
    void followsMultipleHopsUntilLeavingShortHost() {
        String shortUrl = "https://b23.tv/abcXYZ";
        Deque<String> hops = new ArrayDeque<>();
        hops.add("https://b23.tv/nextHop");
        hops.add("https://www.bilibili.com/video/BV1GJ411x7h7");
        String expanded = ShortLinkExpander.expand(shortUrl, url -> hops.isEmpty() ? null : hops.removeFirst());
        assertEquals("https://www.bilibili.com/video/BV1GJ411x7h7", expanded);
    }

    @Test
    void resolvesRelativeLocation() {
        assertEquals("https://v.douyin.com/landing",
                ShortLinkExpander.resolveLocation("https://v.douyin.com/abc", "/landing"));
    }

    @Test
    void nonShortUrlReturnedAsIsWithoutFetching() {
        String longUrl = "https://www.douyin.com/video/7301234567890123456";
        assertEquals(longUrl, ShortLinkExpander.expand(longUrl, url -> {
            throw new AssertionError("不应发起重定向请求: " + url);
        }));
    }

    @Test
    void fetchFailureKeepsOriginalShortUrl() {
        String shortUrl = "https://v.douyin.com/dead/";
        assertEquals(shortUrl, ShortLinkExpander.expand(shortUrl, url -> {
            throw new java.io.IOException("boom");
        }));
    }
}
