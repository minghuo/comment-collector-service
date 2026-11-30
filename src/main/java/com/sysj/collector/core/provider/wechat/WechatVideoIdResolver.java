package com.sysj.collector.core.provider.wechat;

import com.bewilder.filter.CommonExtractor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.HttpUrl;
import org.apache.commons.lang3.StringUtils;

/**
 * 微信视频号 videoId 归一化：评论上游只接受<strong>数字 mid</strong>。
 *
 * <p>对照 auto-task-web {@code WechatVideoCommentProcessor}：
 * <ul>
 *   <li>链接直接带数字 id（如 {@code weixin.qq.com/数字}、{@code feed_id=数字}）→ 直接用；</li>
 *   <li>{@code eid=export/xxx}、{@code weixin.qq.com/export/xxx} 直链、commonFinderJsApi 密文、
 *       {@code finder-preview/pages/sph?id=} 短 id 等非数字形态 → 调互动量全字段更新解析出 mid。</li>
 * </ul>
 */
@Slf4j
final class WechatVideoIdResolver {

    private WechatVideoIdResolver() {
    }

    /**
     * @param pageUrl      原始视频页链接（互动量解析用）
     * @param rawCandidate 调用方已给的 videoId / targetId（可能是数字、export 密文、短 id 或整段 URL）
     * @return 数字 mid；无法解析时 {@code null}
     */
    static String resolveNumericVideoId(String pageUrl, String rawCandidate) {
        if (StringUtils.isNumeric(rawCandidate)) {
            return rawCandidate;
        }

        String url = firstUrl(pageUrl, rawCandidate);
        String extracted = extractRawVideoId(url);
        if (StringUtils.isNumeric(extracted)) {
            return extracted;
        }

        String nonNumericHint = StringUtils.defaultIfBlank(extracted, rawCandidate);
        if (StringUtils.isBlank(url)) {
            log.warn("视频号缺少可解析链接，无法换取数字 mid, candidate={}", nonNumericHint);
            return null;
        }
        log.info("视频号 id 非数字(candidate={})，走互动量 complete 解析数字 mid, url={}",
                nonNumericHint, url);
        return InteractMidClient.resolveNumericMid(url);
    }

    /**
     * 从链接提取原始 videoId（可能仍是非数字）。
     */
    static String extractRawVideoId(String url) {
        if (StringUtils.isBlank(url) || !url.contains("weixin.qq.com")) {
            return null;
        }
        try {
            String fromLib = CommonExtractor.extractorWechatVideoMid(url);
            if (StringUtils.isNotBlank(fromLib)) {
                return fromLib;
            }
            // weixin.qq.com/export/<密文>（CommonExtractor 尚未覆盖）
            if (url.contains("weixin.qq.com/export/")) {
                int idx = url.indexOf("weixin.qq.com/export/");
                String tail = url.substring(idx + "weixin.qq.com/".length());
                int cut = indexOfQueryOrFragment(tail);
                String exportId = cut < 0 ? tail : tail.substring(0, cut);
                if (StringUtils.isNotBlank(exportId)) {
                    return exportId;
                }
            }
            // finder-preview 短链：?id=Ap1YLCL7Ii（bewilder-tools 当前未覆盖）
            if (url.contains("finder-preview/pages/sph")) {
                HttpUrl httpUrl = HttpUrl.parse(url);
                if (httpUrl != null) {
                    String id = httpUrl.queryParameter("id");
                    if (StringUtils.isNotBlank(id)) {
                        return id;
                    }
                }
            }
        } catch (Exception e) {
            log.warn("提取视频号原始 id 失败, url={}: {}", url, e.getMessage());
        }
        return null;
    }

    private static int indexOfQueryOrFragment(String value) {
        int q = value.indexOf('?');
        int h = value.indexOf('#');
        if (q < 0) {
            return h;
        }
        if (h < 0) {
            return q;
        }
        return Math.min(q, h);
    }

    private static String firstUrl(String pageUrl, String rawCandidate) {
        if (looksLikeHttpUrl(pageUrl)) {
            return pageUrl;
        }
        if (looksLikeHttpUrl(rawCandidate)) {
            return rawCandidate;
        }
        return pageUrl;
    }

    private static boolean looksLikeHttpUrl(String value) {
        if (StringUtils.isBlank(value)) {
            return false;
        }
        String lower = value.toLowerCase();
        return lower.startsWith("http://") || lower.startsWith("https://");
    }
}
