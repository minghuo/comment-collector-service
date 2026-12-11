package com.sysj.collector.core.provider.support;

import org.apache.commons.lang3.StringUtils;

/**
 * 用户信息功能码与常用 extra 键。
 */
public final class UserInfoKeys {

    public static final String FEATURE_CODE = "user_info";

    public static final String ACCOUNT_ID = "accountId";
    public static final String SEC_USER_ID = "secUserId";
    public static final String USERNAME = "username";
    public static final String USER_URL_TOKEN = "userUrlToken";

    private UserInfoKeys() {
    }

    public static boolean isUserInfo(String featureCode) {
        return FEATURE_CODE.equalsIgnoreCase(StringUtils.trimToEmpty(featureCode));
    }
}
