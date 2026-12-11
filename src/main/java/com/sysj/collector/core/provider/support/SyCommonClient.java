package com.sysj.collector.core.provider.support;

import com.sysj.collector.constants.SyConstants;
import com.sysj.http.HttpUtil;
import org.apache.commons.lang3.StringUtils;

import java.util.Map;
import java.util.StringJoiner;

/**
 * 尚亿通用数据获取接口客户端。
 *
 * <p>URL 拼装约定：{@code SyConstants.getBaseUrl() + "api/v1/common/" + TikHub 文档路径}。
 * HTTP 方法与 TikHub 文档一致；鉴权复用 {@link ProviderHeaders#syHeaders()}。
 *
 * <p>例：TikHub {@code /api/v1/douyin/app/v3/fetch_video_comments} →
 * {@code {base}api/v1/common/api/v1/douyin/app/v3/fetch_video_comments}。
 */
public final class SyCommonClient {

    private static final String COMMON_PREFIX = "api/v1/common/";

    private static final HttpUtil HTTP = HttpUtilProvider.apiClient();

    private SyCommonClient() {
    }

    /**
     * 拼装尚亿通用代理完整 URL（不含 query）。
     *
     * @param tikhubPath TikHub 文档中的接口路径，可带或不带前导 {@code /}
     */
    public static String buildUrl(String tikhubPath) {
        String path = StringUtils.stripStart(StringUtils.defaultString(tikhubPath), "/");
        String base = SyConstants.getBaseUrl();
        if (base == null) {
            base = "";
        }
        return base + COMMON_PREFIX + path;
    }

    /** GET：将 query 拼到 URL 后请求。 */
    public static String get(String tikhubPath, Map<String, String> query) throws java.io.IOException {
        return HTTP.getString(withQuery(buildUrl(tikhubPath), query), ProviderHeaders.syHeaders(), false);
    }

    /** POST JSON body。 */
    public static String postJson(String tikhubPath, String jsonBody) throws java.io.IOException {
        return HTTP.postJsonString(buildUrl(tikhubPath),
                StringUtils.defaultIfBlank(jsonBody, "{}"),
                ProviderHeaders.syHeaders(), false);
    }

    static String withQuery(String url, Map<String, String> query) {
        if (query == null || query.isEmpty()) {
            return url;
        }
        StringJoiner joiner = new StringJoiner("&");
        for (Map.Entry<String, String> e : query.entrySet()) {
            if (StringUtils.isBlank(e.getKey()) || e.getValue() == null) {
                continue;
            }
            joiner.add(ProviderUrls.encodeParam(e.getKey()) + "=" + ProviderUrls.encodeParam(e.getValue()));
        }
        String qs = joiner.toString();
        if (qs.isEmpty()) {
            return url;
        }
        return url + (url.contains("?") ? "&" : "?") + qs;
    }
}
