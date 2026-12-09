package com.sysj.collector.model;

import com.sysj.collector.core.pipeline.PipelineRequest;
import com.sysj.collector.core.provider.support.UserInfoKeys;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.commons.lang3.StringUtils;

import java.util.List;
import java.util.Map;

/**
 * 用户信息采集请求（featureCode={@code user_info}）。
 *
 * <p>异步链路仍以 {@link CommentCollectRequest} 入队，消费侧 {@link #from(CommentCollectRequest)} 转换。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserInfoCollectRequest implements PipelineRequest {

    private String platformCode;
    private String featureCode;
    private String accountId;
    private String fromUrl;
    private String userId;
    private String userTierCode;
    private String specifiedProviderKey;
    private String taskId;
    private String subTaskId;
    private List<String> requiredCapabilities;
    private List<String> excludedCapabilities;
    private Map<String, String> extra;

    public String resolveAccountId() {
        if (StringUtils.isNotBlank(accountId)) {
            return accountId.trim();
        }
        String fromExtra = extraValue(UserInfoKeys.ACCOUNT_ID);
        if (fromExtra != null) {
            return fromExtra;
        }
        return StringUtils.trimToNull(fromUrl);
    }

    public String extraValue(String key) {
        return extra == null ? null : StringUtils.trimToNull(extra.get(key));
    }

    public static UserInfoCollectRequest from(CommentCollectRequest request) {
        if (request == null) {
            return null;
        }
        String accountId = request.getExtra() == null ? null
                : StringUtils.trimToNull(request.getExtra().get(UserInfoKeys.ACCOUNT_ID));
        if (accountId == null) {
            accountId = StringUtils.trimToNull(request.getTargetId());
        }
        return UserInfoCollectRequest.builder()
                .platformCode(request.getPlatformCode())
                .featureCode(request.getFeatureCode())
                .accountId(accountId)
                .fromUrl(request.getFromUrl())
                .userId(request.getUserId())
                .userTierCode(request.getUserTierCode())
                .specifiedProviderKey(request.getSpecifiedProviderKey())
                .taskId(request.getTaskId())
                .subTaskId(request.getSubTaskId())
                .requiredCapabilities(request.getRequiredCapabilities())
                .excludedCapabilities(request.getExcludedCapabilities())
                .extra(request.getExtra())
                .build();
    }
}
