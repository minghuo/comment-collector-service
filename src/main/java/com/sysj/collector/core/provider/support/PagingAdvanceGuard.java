package com.sysj.collector.core.provider.support;

import com.sysj.collector.model.CommonEntity;
import org.apache.commons.lang3.StringUtils;

import java.util.List;

/**
 * 假 hasMore 收敛：本页无数据、或游标相对请求未前进时，强制结束翻页。
 */
public final class PagingAdvanceGuard {

    private PagingAdvanceGuard() {
    }

    /**
     * 游标型：仅当 {@code next} 非空且相对 {@code requestCursor} 有前进时才允许继续。
     * 本页无数据时一律停止（避免空转）。
     *
     * @return 是否应继续翻页
     */
    public static boolean allowContinue(boolean upstreamHasMore, String nextCursor,
                                        String requestCursor, boolean pageHadItems) {
        if (!upstreamHasMore || !pageHadItems) {
            return false;
        }
        if (StringUtils.isBlank(nextCursor)) {
            return false;
        }
        return !StringUtils.equals(nextCursor, StringUtils.defaultString(requestCursor));
    }

    /**
     * 就地收敛 {@link CommonEntity} 的 hasMore/nextUrl（列表空或 next 无效则停）。
     */
    public static <T> void clampEmptyOrBlankNext(CommonEntity<T> entity) {
        if (entity == null || !Boolean.TRUE.equals(entity.getHaseMore())) {
            return;
        }
        List<T> data = entity.getDataList();
        if (data == null || data.isEmpty() || StringUtils.isBlank(entity.getNextUrl())) {
            entity.setHaseMore(false);
            entity.setNextUrl(null);
        }
    }
}
