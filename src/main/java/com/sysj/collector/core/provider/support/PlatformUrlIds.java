package com.sysj.collector.core.provider.support;

import com.bewilder.filter.CommonExtractor;
import com.sysj.collector.core.router.ShortLinkExpander;
import org.apache.commons.lang3.StringUtils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 平台内容 ID 解析（在 {@link CommonExtractor} 之上补短链展开与库未覆盖形态）。
 *
 * <p>短链先经 {@link ShortLinkExpander} 落到长链，再走库解析；快手分享短链常落到
 * {@code *.chenzhongtech.com/fw/photo/{id}}，bewilder-tools 目前只认
 * {@code c.kuaishou.com/fw/photo}，此处用同一 path 规则兜底。
 */
public final class PlatformUrlIds {

    private static final Pattern KS_FW_PHOTO =
            Pattern.compile("/fw/photo/([A-Za-z0-9_-]+)");

    private PlatformUrlIds() {
    }

    /**
     * 抖音 aweme / video id：显式 mid &gt; 展开后的 {@link CommonExtractor#extractorDyMid}。
     */
    public static String douyin(String explicitMid, String... urlCandidates) {
        if (isPlainId(explicitMid)) {
            return explicitMid.trim();
        }
        for (String candidate : prepend(explicitMid, urlCandidates)) {
            if (StringUtils.isBlank(candidate)) {
                continue;
            }
            String expanded = ShortLinkExpander.expand(candidate);
            String id = CommonExtractor.extractorDyMid(expanded);
            if (StringUtils.isNotBlank(id)) {
                return id;
            }
            // 短链展开后偶发仍是 HTML 落地：再试路径末段数字
            String seg = ProviderUrls.lastPathSegment(expanded);
            if (seg != null && seg.matches("\\d{15,25}")) {
                return seg;
            }
        }
        return null;
    }

    /**
     * 快手 video / photo id：显式 mid &gt; 库解析 &gt; {@code /fw/photo/{id}}。
     */
    public static String kuaishou(String explicitMid, String... urlCandidates) {
        if (isPlainId(explicitMid)) {
            return explicitMid.trim();
        }
        for (String candidate : prepend(explicitMid, urlCandidates)) {
            if (StringUtils.isBlank(candidate)) {
                continue;
            }
            String expanded = ShortLinkExpander.expand(candidate);
            String id = CommonExtractor.extractorKsMid(expanded);
            if (StringUtils.isNotBlank(id)) {
                return id;
            }
            id = kuaishouFwPhotoId(expanded);
            if (StringUtils.isNotBlank(id)) {
                return id;
            }
        }
        return null;
    }

    /**
     * 小红书笔记 id：显式 mid &gt; 展开后的 {@link CommonExtractor#extractorXhsNoteId}。
     */
    public static String xhs(String explicitMid, String... urlCandidates) {
        if (isPlainId(explicitMid)) {
            return explicitMid.trim();
        }
        for (String candidate : prepend(explicitMid, urlCandidates)) {
            if (StringUtils.isBlank(candidate)) {
                continue;
            }
            String expanded = ShortLinkExpander.expand(candidate);
            String id = CommonExtractor.extractorXhsNoteId(expanded);
            if (StringUtils.isNotBlank(id)) {
                return id;
            }
        }
        return null;
    }

    /** 供路由器判定：长链库解析，或 fw/photo / chenzhongtech 形态。 */
    public static boolean isKuaishouContentUrl(String url) {
        if (StringUtils.isBlank(url)) {
            return false;
        }
        return StringUtils.isNotBlank(CommonExtractor.extractorKsMid(url))
                || StringUtils.isNotBlank(kuaishouFwPhotoId(url));
    }

    static String kuaishouFwPhotoId(String url) {
        if (StringUtils.isBlank(url)) {
            return null;
        }
        if (!(url.contains("/fw/photo/")
                || url.contains("chenzhongtech.com")
                || url.contains("kuaishou.com")
                || url.contains("gifshow.com"))) {
            return null;
        }
        Matcher matcher = KS_FW_PHOTO.matcher(url);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static boolean isPlainId(String value) {
        return StringUtils.isNotBlank(value)
                && !value.contains("://")
                && !value.contains("/");
    }

    private static String[] prepend(String first, String... rest) {
        if (rest == null || rest.length == 0) {
            return new String[]{first};
        }
        String[] all = new String[rest.length + 1];
        all[0] = first;
        System.arraycopy(rest, 0, all, 1, rest.length);
        return all;
    }
}
