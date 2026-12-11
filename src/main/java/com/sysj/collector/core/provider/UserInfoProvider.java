package com.sysj.collector.core.provider;

import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.UserInfo;
import com.sysj.collector.model.UserInfoCollectRequest;

/**
 * 用户信息供应商契约：给定账号标识，返回该账号的资料快照（通常一页/一次）。
 *
 * <p>与 {@link CommentProvider}/{@link AccountHistoryProvider} 并列；Bean 名约定
 * {@code {platform}_sy_user_info}（尚亿通用代理）或其它渠道后缀。
 */
public interface UserInfoProvider {

    String providerKey();

    /**
     * 拉取用户资料。
     *
     * @return {@code dataList} 通常 0~1 条；失败时 {@code status != STATUS_SUCCESS}
     */
    CommonEntity<UserInfo> fetchUserInfo(UserInfoCollectRequest request);
}
