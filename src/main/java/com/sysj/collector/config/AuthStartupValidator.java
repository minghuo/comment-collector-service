package com.sysj.collector.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 生产鉴权启动校验：pro profile 下若开启鉴权/写保护但密钥为空，拒绝启动（fail-fast）。
 *
 * <p>避免"以为开了鉴权、实际因空密钥导致全拒或写保护形同虚设却无人察觉"。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuthStartupValidator implements ApplicationRunner {

    private final Environment environment;
    private final ApiKeyAuthenticator apiKeyAuthenticator;

    @Value("${collector.auth.enabled:false}")
    private boolean authEnabled;

    @Value("${collector.auth.api-keys:}")
    private String apiKeys;

    @Value("${collector.auth.api-key-owners:}")
    private String apiKeyOwners;

    @Value("${collector.auth.admin-keys:}")
    private String adminKeys;

    @Value("${collector.auth.task-isolation-enabled:false}")
    private boolean taskIsolationEnabled;

    @Value("${collector.config.protect-writes:false}")
    private boolean protectWrites;

    @Value("${collector.auth.queue-status-require-admin:false}")
    private boolean queueStatusRequireAdmin;

    @Override
    public void run(ApplicationArguments args) {
        boolean pro = Arrays.asList(environment.getActiveProfiles()).contains("pro");
        if (!pro) {
            return;
        }

        List<String> problems = new ArrayList<>();
        if (authEnabled && StringUtils.isBlank(apiKeys)) {
            problems.add("collector.auth.enabled=true 但 collector.auth.api-keys / COLLECTOR_API_KEYS 为空");
        }
        if (taskIsolationEnabled && StringUtils.isBlank(apiKeyOwners)) {
            problems.add("collector.auth.task-isolation-enabled=true 但 collector.auth.api-key-owners / COLLECTOR_API_KEY_OWNERS 为空");
        }
        if (taskIsolationEnabled || authEnabled) {
            int missingOwners = apiKeyAuthenticator.keysMissingOwnerCount();
            if (missingOwners > 0) {
                problems.add("有 " + missingOwners
                        + " 个 collector.auth.api-keys 未在 collector.auth.api-key-owners 中映射 owner");
            }
        }
        if ((protectWrites || queueStatusRequireAdmin) && StringUtils.isBlank(adminKeys)) {
            problems.add("写保护或队列状态管理员保护已开启，但 collector.auth.admin-keys / COLLECTOR_ADMIN_KEYS 为空");
        }
        if (!problems.isEmpty()) {
            String detail = String.join("; ", problems);
            log.error("生产鉴权启动校验失败: {}", detail);
            throw new IllegalStateException("生产鉴权配置不完整，拒绝启动: " + detail);
        }
        log.info("生产鉴权启动校验通过: authEnabled={} taskIsolation={} protectWrites={} queueStatusAdmin={} authenticator.enabled={}",
                authEnabled, taskIsolationEnabled, protectWrites, queueStatusRequireAdmin,
                apiKeyAuthenticator.enabled());
    }
}
