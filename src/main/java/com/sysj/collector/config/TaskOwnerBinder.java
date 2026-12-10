package com.sysj.collector.config;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 创建任务时将 {@code userId} 绑定到 API Key owner，防止调用方冒用他人身份写入。
 *
 * <p>在 {@code collector.auth.task-isolation-enabled=true}（或鉴权开启且存在 owner 映射）时生效：
 * 以密钥映射身份为准；请求体 userId 若填写且不一致则 403。
 */
@Component
@RequiredArgsConstructor
public class TaskOwnerBinder {

    private final ApiKeyAuthenticator apiKeyAuthenticator;

    @Value("${collector.auth.task-isolation-enabled:false}")
    private boolean taskIsolationEnabled;

    /**
     * @param requestedUserId 请求体中的 userId（可空）
     * @return 应写入主任务的 userId
     */
    public String bind(String requestedUserId, HttpServletRequest httpRequest) {
        String key = httpRequest == null ? null
                : httpRequest.getHeader(apiKeyAuthenticator.headerName());
        String owner = apiKeyAuthenticator.ownerOf(key);

        boolean mustBind = taskIsolationEnabled
                || (apiKeyAuthenticator.enabled() && StringUtils.isNotBlank(owner));

        if (!mustBind) {
            return requestedUserId;
        }

        if (StringUtils.isBlank(owner)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "无法识别调用方身份：请配置 collector.auth.api-key-owners 并携带有效 "
                            + apiKeyAuthenticator.headerName());
        }

        if (StringUtils.isNotBlank(requestedUserId)
                && !constantTimeEquals(requestedUserId.trim(), owner)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "请求 userId 与 API Key 归属不一致");
        }
        return owner;
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
