package com.sysj.collector.core.provider.wechat;

import com.alibaba.fastjson2.JSONObject;
import com.sysj.collector.constants.SyTikHubPaths;
import com.sysj.collector.core.provider.Capability;
import com.sysj.collector.core.provider.ProviderCapability;
import com.sysj.collector.core.provider.ProviderMeta;
import com.sysj.collector.core.provider.UserInfoProvider;
import com.sysj.collector.core.provider.support.SyCommonClient;
import com.sysj.collector.core.provider.support.SyTikHubResponses;
import com.sysj.collector.core.provider.support.UserInfoKeys;
import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.CommonStatusEnum;
import com.sysj.collector.model.UserInfo;
import com.sysj.collector.model.UserInfoCollectRequest;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 微信公众号用户信息 - 尚亿通用代理（TikHub MP V2 {@code fetch_account_profile}）。
 */
@ProviderCapability({Capability.SYNC_SUPPORTED})
@ProviderMeta(platform = "wechat", feature = "user_info", name = "公众号-尚亿用户信息",
        featureName = "公众号用户信息", ratePerSecond = 0.5, maxRetry = 2, priority = 40,
        timeoutMs = 35000)
@Slf4j
@Component("wechat_sy_user_info")
public class WechatSyUserInfoProvider implements UserInfoProvider {

    public static final String PROVIDER_KEY = "wechat_sy_user_info";

    @Override
    public String providerKey() {
        return PROVIDER_KEY;
    }

    @Override
    public CommonEntity<UserInfo> fetchUserInfo(UserInfoCollectRequest request) {
        Map<String, String> extra = request.getExtra() == null ? Map.of() : request.getExtra();
        String username = StringUtils.firstNonBlank(
                extra.get(UserInfoKeys.USERNAME),
                extra.get("username"),
                request.resolveAccountId());
        if (StringUtils.isBlank(username)) {
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_PARAM, "缺少公众号 username（gh_…）");
        }
        JSONObject bodyJson = new JSONObject();
        bodyJson.put("username", username);
        if (StringUtils.isNotBlank(extra.get("raw"))) {
            bodyJson.put("raw", Boolean.parseBoolean(extra.get("raw")));
        } else {
            bodyJson.put("raw", false);
        }
        log.info("[wechat-sy-user] username={}", username);
        try {
            String body = SyCommonClient.postJson(SyTikHubPaths.WECHAT_MP_ACCOUNT_PROFILE, bodyJson.toJSONString());
            if (!SyTikHubResponses.isOk(body)) {
                return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR,
                        "上游失败: " + SyTikHubResponses.message(body));
            }
            UserInfo info = UserInfo.buildFromWechatMp(SyTikHubResponses.dataJson(body));
            if (info == null || StringUtils.isAllBlank(info.getUserId(), info.getUniqueId())) {
                return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, "用户信息解析为空");
            }
            return SyTikHubResponses.ok(List.of(info), false, null);
        } catch (Exception e) {
            log.warn("[wechat-sy-user] failed: {}", e.getMessage());
            return SyTikHubResponses.fail(CommonStatusEnum.STATUS_ERROR, e.getMessage());
        }
    }
}
