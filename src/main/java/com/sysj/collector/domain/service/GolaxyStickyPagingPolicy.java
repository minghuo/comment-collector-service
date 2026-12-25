package com.sysj.collector.domain.service;

import com.sysj.collector.core.provider.support.PlatformCursorKeys;
import com.sysj.collector.core.provider.support.UpstreamTransient;
import org.apache.commons.lang3.StringUtils;

/**
 * 上游瞬时失败同游标软续采判定（纯计算，便于单测）。
 *
 * <p>管线 / 子任务重投耗尽后，若仍是 {@link UpstreamTransient} 标记（Golaxy / 尚亿）且自动翻页开启，
 * 用「同页/同游标」再开一条续采子任务，避免整条翻页链被掐断。
 */
public final class GolaxyStickyPagingPolicy {

    private GolaxyStickyPagingPolicy() {
    }

    /**
     * @param autoPageEnabled 任务级/全局自动翻页是否开启
     * @param errorMessage    失败消息（需含 {@code GOLAXY_TRANSIENT:} 或 {@code SY_TRANSIENT:}）
     * @param stickyRetryCount 当前子任务已累计的软续采次数
     * @param stickyMax       软续采预算上限
     * @param parentDepth     当前子任务翻页深度（pageCount）
     * @param maxPages        自动翻页最大深度
     */
    public static boolean shouldSticky(boolean autoPageEnabled, String errorMessage,
                                       int stickyRetryCount, int stickyMax,
                                       int parentDepth, int maxPages) {
        if (!autoPageEnabled) {
            return false;
        }
        if (!UpstreamTransient.isTransientMessage(errorMessage)) {
            return false;
        }
        if (stickyMax <= 0 || stickyRetryCount >= stickyMax) {
            return false;
        }
        // 下一条续采深度 = parentDepth + 1，不得超过 maxPages
        return parentDepth < maxPages;
    }

    /**
     * 解析同游标软续采应回填的 pageCursor。
     *
     * <ul>
     *   <li>页码平台：失败页页码（字符串）</li>
     *   <li>游标平台：失败页请求所用游标；首页为 {@code null}</li>
     * </ul>
     */
    public static String stickyCursor(PlatformCursorKeys.PagingMode mode,
                                      int parentPage, String parentPageCursor) {
        if (mode == null) {
            return parentPageCursor;
        }
        if (mode.type() == PlatformCursorKeys.Type.PAGE_INCREMENT) {
            return String.valueOf(Math.max(1, parentPage));
        }
        return StringUtils.isBlank(parentPageCursor) ? null : parentPageCursor;
    }
}
