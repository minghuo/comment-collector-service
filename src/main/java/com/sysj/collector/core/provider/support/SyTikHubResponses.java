package com.sysj.collector.core.provider.support;

import com.bewilder.parser.CommonParser;
import com.bewilder.tools.CommonTools;
import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.CommonStatusEnum;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * TikHub / 尚亿通用代理响应解析小工具。
 *
 * <p>TikHub 外层通常是 {@code {code, data, message}}，成功码多为 {@code 200}；
 * 内层偶发平台原生 {@code status_code=0}。本类只做宽松判定，供各 Sy 供应商复用。
 *
 * <p>嵌套游标（B 站 {@code data.cursor} 对象、抖音 {@code max_cursor} 等）优先用本类专用方法，
 * 或由 Provider 覆盖 {@link #mapList} 的结果；勿假定通用 {@link #cursor} 能读到所有平台。
 */
public final class SyTikHubResponses {

    private SyTikHubResponses() {
    }

    /** 外层业务是否成功：无 code 视为透传成功；有 code 则要求 200 或 0。 */
    public static boolean isOk(String body) {
        if (StringUtils.isBlank(body)) {
            return false;
        }
        String code = CommonParser.getJsonPathOne(body, "$.code");
        if (StringUtils.isBlank(code)) {
            return true;
        }
        Integer n = CommonTools.stringToInteger(code);
        return n != null && (n == 200 || n == 0);
    }

    /** 空包 / code=500 /「请重试」视为尚亿瞬时故障。 */
    public static boolean isTransientFailureBody(String body) {
        if (StringUtils.isBlank(body)) {
            return true;
        }
        String code = CommonParser.getJsonPathOne(body, "$.code");
        Integer n = CommonTools.stringToInteger(code);
        return UpstreamTransient.isTransientUpstreamCode(n, message(body));
    }

    public static String message(String body) {
        String msg = CommonParser.getJsonPathOne(body, "$.message");
        if (StringUtils.isBlank(msg)) {
            msg = CommonParser.getJsonPathOne(body, "$.msg");
        }
        return msg;
    }

    /** 取内层 data 对象 JSON 字符串；取不到时返回原 body。 */
    public static String dataJson(String body) {
        String data = CommonParser.getJsonPathOne(body, "$.data");
        return StringUtils.isNotBlank(data) ? data : body;
    }

    /** 按候选 JSONPath 依次取列表，返回首个非空。 */
    public static List<String> firstList(String json, String... paths) {
        if (StringUtils.isBlank(json) || paths == null) {
            return List.of();
        }
        for (String path : paths) {
            List<String> list = CommonParser.getJsonPathMany(json, path);
            if (list != null && !list.isEmpty()) {
                return list;
            }
        }
        return List.of();
    }

    /**
     * 按候选 JSONPath 取首个非空<strong>标量</strong>。
     * 跳过以 {@code {}[]} 开头的对象/数组串，避免把整个 JSON 节点当游标。
     */
    public static String firstText(String json, String... paths) {
        if (StringUtils.isBlank(json) || paths == null) {
            return null;
        }
        for (String path : paths) {
            String v = CommonParser.getJsonPathOne(json, path);
            if (isScalarText(v)) {
                return v;
            }
        }
        return null;
    }

    /** 非空、非 "null"、且不是 JSON 对象/数组字面量。 */
    public static boolean isScalarText(String v) {
        if (StringUtils.isBlank(v) || "null".equalsIgnoreCase(v)) {
            return false;
        }
        String t = v.trim();
        return !(t.startsWith("{") || t.startsWith("["));
    }

    /**
     * 宽松 has_more：支持 1/true；同时识别 {@code is_end}（含 B 站 {@code data.cursor.is_end}）取反。
     */
    public static boolean hasMore(String json, String... paths) {
        if (paths != null && paths.length > 0) {
            String raw = firstText(json, paths);
            return isTruthy(raw);
        }
        String raw = firstText(json,
                "$.has_more", "$.data.has_more", "$.hasMore", "$.data.hasMore",
                "$.data.data.has_more");
        if (raw != null) {
            return isTruthy(raw);
        }
        // is_end / isEnd：真=末页 → 无更多
        String ended = firstText(json,
                "$.is_end", "$.data.is_end", "$.isEnd", "$.data.isEnd",
                "$.paging.is_end", "$.data.paging.is_end",
                "$.data.data.is_end",
                "$.data.cursor.is_end", "$.cursor.is_end",
                "$.data.cursor.isEnd", "$.cursor.isEnd");
        if (ended != null) {
            return !isTruthy(ended);
        }
        return false;
    }

    /**
     * 显式读取 has_more 标志；字段缺失返回 {@code null}（与「假」区分，供启发式兜底）。
     */
    public static Boolean hasMoreFlag(String json) {
        if (StringUtils.isBlank(json)) {
            return null;
        }
        String raw = firstText(json,
                "$.has_more", "$.data.has_more", "$.hasMore", "$.data.hasMore",
                "$.data.data.has_more");
        if (raw == null) {
            return null;
        }
        return isTruthy(raw);
    }

    /** 快手 pcursor：有值且不是 {@code no_more} 才算还有下一页。 */
    public static boolean pcursorHasMore(String pcursor) {
        return StringUtils.isNotBlank(pcursor) && !"no_more".equalsIgnoreCase(pcursor.trim());
    }

    public static boolean isTruthy(String raw) {
        if (raw == null) {
            return false;
        }
        String t = raw.trim();
        return "1".equals(t) || "true".equalsIgnoreCase(t);
    }

    public static String cursor(String json, String... paths) {
        return firstText(json, paths == null || paths.length == 0
                ? new String[]{
                // 标量游标优先；对象型 $.data.cursor 会被 isScalarText 跳过
                "$.cursor", "$.data.cursor", "$.data.data.cursor",
                "$.data.cursor.pagination_reply.next_offset",
                "$.cursor.pagination_reply.next_offset",
                "$.max_cursor", "$.data.max_cursor",
                "$.pcursor", "$.data.pcursor", "$.data.data.pcursor",
                "$.next_offset", "$.data.next_offset",
                "$.next_cursor", "$.data.next_cursor", "$.last_buffer", "$.data.last_buffer",
                "$.pagination.buffer", "$.data.pagination.buffer", "$.offset", "$.data.offset"
        }
                : paths);
    }

    /**
     * B 站评论下一页 offset：{@code data.cursor.pagination_reply.next_offset}（opaque 字符串）。
     */
    public static String biliCommentNextOffset(String body) {
        return firstText(body,
                "$.data.cursor.pagination_reply.next_offset",
                "$.data.data.cursor.pagination_reply.next_offset",
                "$.cursor.pagination_reply.next_offset",
                "$.data.cursor.next_offset",
                "$.data.next_offset");
    }

    /**
     * B 站评论是否还有下一页：优先 {@code data.cursor.is_end}；无该字段时回退 {@link #hasMore}。
     */
    public static boolean biliCommentHasMore(String body) {
        String ended = firstText(body,
                "$.data.cursor.is_end", "$.data.data.cursor.is_end",
                "$.cursor.is_end", "$.data.cursor.isEnd");
        if (ended != null) {
            return !isTruthy(ended);
        }
        return hasMore(body);
    }

    /**
     * 抖音用户作品列表游标：优先 {@code max_cursor}，避免被无关 {@code cursor} 抢键。
     */
    public static String douyinMaxCursor(String body) {
        return firstText(body,
                "$.data.max_cursor", "$.max_cursor",
                "$.data.data.max_cursor");
    }

    public static Map<String, String> query() {
        return new LinkedHashMap<>();
    }

    public static void putIfPresent(Map<String, String> query, String key, String value) {
        if (query == null || StringUtils.isBlank(key) || StringUtils.isBlank(value)) {
            return;
        }
        query.put(key, value);
    }

    public static <T> CommonEntity<T> fail(CommonStatusEnum status, String msg) {
        return CommonEntity.<T>builder()
                .haseMore(false)
                .status(status == null ? CommonStatusEnum.STATUS_ERROR : status)
                .msg(StringUtils.abbreviate(msg, 200))
                .build();
    }

    /** 网络/空包等瞬时失败（带 {@link UpstreamTransient#SY_PREFIX}，可软续采）。 */
    public static <T> CommonEntity<T> transientFail(String msg) {
        return fail(CommonStatusEnum.STATUS_ERROR,
                UpstreamTransient.SY_PREFIX + StringUtils.defaultString(msg));
    }

    public static <T> CommonEntity<T> ok(List<T> items, boolean more, String next) {
        return CommonEntity.<T>builder()
                .haseMore(more)
                .nextUrl(more ? StringUtils.trimToNull(next) : null)
                .status(CommonStatusEnum.STATUS_SUCCESS)
                .dataList(items == null ? List.of() : items)
                .build();
    }

    public static <T> CommonEntity<T> mapList(String body, Function<String, T> mapper, String... listPaths) {
        if (!isOk(body)) {
            String detail = "上游失败: " + message(body);
            if (isTransientFailureBody(body)) {
                return fail(CommonStatusEnum.STATUS_ERROR, UpstreamTransient.SY_PREFIX + detail);
            }
            return fail(CommonStatusEnum.STATUS_ERROR, detail);
        }
        String data = dataJson(body);
        List<String> raw = firstList(body, listPaths);
        if (raw.isEmpty()) {
            raw = firstList(data, stripDataPrefix(listPaths));
        }
        List<T> items = new ArrayList<>();
        for (String one : raw) {
            T mapped = mapper.apply(one);
            if (mapped != null) {
                items.add(mapped);
            }
        }
        boolean more = hasMore(body) || hasMore(data);
        String next = cursor(body);
        if (StringUtils.isBlank(next)) {
            next = cursor(data);
        }
        // 快手：pcursor=no_more 视为结束
        if (StringUtils.isNotBlank(next) && "no_more".equalsIgnoreCase(next.trim())) {
            more = false;
            next = null;
        } else if (pcursorHasMore(next) && !more) {
            // 仅有 pcursor、无 has_more 字段时（快手常见），以 pcursor 为准
            String p = firstText(body, "$.pcursor", "$.data.pcursor", "$.data.data.pcursor");
            if (StringUtils.isBlank(p)) {
                p = firstText(data, "$.pcursor");
            }
            if (pcursorHasMore(p)) {
                more = true;
                next = p;
            }
        }
        // 假 hasMore：本页 0 条强制结束（调用方仍可事后覆盖 nextUrl/hasMore）
        if (more && items.isEmpty()) {
            more = false;
            next = null;
        }
        // 保留 more=true 且 next 暂空：允许调用方事后补 nextUrl（微信 is_end/next_offset、B站 page+1 等）
        return ok(items, more, more ? StringUtils.trimToNull(next) : null);
    }

    private static String[] stripDataPrefix(String[] paths) {
        if (paths == null) {
            return new String[0];
        }
        String[] out = new String[paths.length];
        for (int i = 0; i < paths.length; i++) {
            String p = paths[i];
            out[i] = p != null && p.startsWith("$.data.") ? "$." + p.substring("$.data.".length()) : p;
        }
        return out;
    }
}
