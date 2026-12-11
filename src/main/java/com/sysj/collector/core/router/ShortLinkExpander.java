package com.sysj.collector.core.router;

import com.sysj.collector.core.provider.support.HttpUtilProvider;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * 主流平台分享短链 → 真实落地页展开。
 *
 * <p>异步分派时 {@link LinkPlatformRouter} 与多数供应商的 mid 解析都依赖长链形态
 * （如 {@code douyin.com/video/{id}}、{@code kuaishou.com/short-video/{id}}）。
 * {@code v.douyin.com} / {@code v.kuaishou.com} / {@code b23.tv} 等短链本身提不出 mid，
 * 需要先读一次 HTTP {@code Location}（对照 smart-data-tool 对抖音短链、
 * {@code HttpUtil#getRedirectUrl} 的用法）。
 *
 * <p>本类只负责「短域 → 非短域」的重定向跟随，不做平台识别；识别仍由路由器完成。
 * 快手短链常落到 {@code chenzhongtech.com/fw/photo/{id}}，该形态由路由器/供应商侧
 * 的 {@code /fw/photo/} 解析补齐（bewilder-tools 的 {@code extractorKsMid} 尚未覆盖）。
 */
@Slf4j
public final class ShortLinkExpander {

    /** 需要展开的分享短链 host（小写）。 */
    private static final Set<String> SHORT_HOSTS = Set.of(
            "v.douyin.com",
            "v.kuaishou.com",
            "b23.tv",
            "xhslink.com",
            "www.xhslink.com",
            "xhslink.cn",
            "www.xhslink.cn",
            "t.cn"
    );

    private static final int MAX_HOPS = 5;

    @FunctionalInterface
    public interface RedirectFetcher {
        /** 禁止自动跟随，只读一跳 {@code Location}；失败抛异常。 */
        String fetch(String url) throws IOException;
    }

    private static final RedirectFetcher DEFAULT_FETCHER =
            url -> HttpUtilProvider.localClient().getRedirectUrl(url, false);

    private ShortLinkExpander() {
    }

    /** 是否为已知分享短链（按 host 判定）。 */
    public static boolean isShortLink(String url) {
        return isShortHost(hostOf(url));
    }

    /**
     * 若是短链则跟随重定向至非短域落地页；否则原样返回。
     *
     * <p>展开失败（网络错误、无 Location）时回退原 URL，由后续路由给出「无法识别」，
     * 避免把瞬时网络故障误报成别的错误码。
     */
    public static String expand(String url) {
        return expand(url, DEFAULT_FETCHER);
    }

    /** 可注入 fetcher，供单测模拟 Location 链。 */
    public static String expand(String url, RedirectFetcher fetcher) {
        if (StringUtils.isBlank(url) || fetcher == null || !isShortLink(url)) {
            return url;
        }
        String current = url.trim();
        for (int hop = 0; hop < MAX_HOPS; hop++) {
            if (!isShortHost(hostOf(current))) {
                break;
            }
            String location;
            try {
                location = fetcher.fetch(current);
            } catch (Exception e) {
                log.warn("[short-link] 展开失败，保留原链: {} → {}", current, e.getMessage());
                return url;
            }
            if (StringUtils.isBlank(location)) {
                log.warn("[short-link] 无 Location，保留原链: {}", current);
                return url;
            }
            String next = resolveLocation(current, location.trim());
            if (StringUtils.isBlank(next) || next.equals(current)) {
                break;
            }
            log.info("[short-link] 展开 {} → {}", current, next);
            current = next;
        }
        return current;
    }

    private static boolean isShortHost(String host) {
        if (StringUtils.isBlank(host)) {
            return false;
        }
        String h = host.toLowerCase(Locale.ROOT);
        if (SHORT_HOSTS.contains(h)) {
            return true;
        }
        // 兼容 *.xhslink.com 等子域
        return h.endsWith(".xhslink.com") || h.endsWith(".xhslink.cn");
    }

    static String hostOf(String url) {
        if (StringUtils.isBlank(url)) {
            return null;
        }
        try {
            String host = URI.create(url.trim()).getHost();
            return StringUtils.isBlank(host) ? null : host.toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return null;
        }
    }

    /** 绝对/相对 Location 都解析成绝对 URL。 */
    static String resolveLocation(String currentUrl, String location) {
        if (StringUtils.isBlank(location)) {
            return null;
        }
        if (location.startsWith("http://") || location.startsWith("https://")) {
            return location;
        }
        try {
            return URI.create(currentUrl).resolve(location).toString();
        } catch (Exception e) {
            return location;
        }
    }
}
