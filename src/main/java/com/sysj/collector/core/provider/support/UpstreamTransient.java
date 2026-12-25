package com.sysj.collector.core.provider.support;

import org.apache.commons.lang3.StringUtils;

/**
 * 上游瞬时失败标记（Golaxy / 尚亿共用）。
 *
 * <p>带此前缀的失败：管线仍可重试；耗尽后任务层可同游标软续采；熔断上报不计失败率。
 */
public final class UpstreamTransient {

    /** 中科天玑间歇 500 / 空包。 */
    public static final String GOLAXY_PREFIX = "GOLAXY_TRANSIENT:";

    /** 尚亿 / TikHub 间歇 500 / 空包 / 请重试。 */
    public static final String SY_PREFIX = "SY_TRANSIENT:";

    private UpstreamTransient() {
    }

    public static boolean isTransientMessage(String message) {
        if (StringUtils.isBlank(message)) {
            return false;
        }
        return message.contains(GOLAXY_PREFIX) || message.contains(SY_PREFIX);
    }

    public static boolean isTransientFailure(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (isTransientMessage(t.getMessage())) {
                return true;
            }
        }
        return false;
    }

    /** code=500 或文案含「请重试」。 */
    public static boolean isTransientUpstreamCode(Integer code, String message) {
        if (code != null && code == 500) {
            return true;
        }
        return StringUtils.isNotBlank(message) && message.contains("请重试");
    }
}
