package com.sysj.collector.core.provider.wechat;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.bewilder.tools.CommonTools;
import com.sysj.collector.config.CommonConfig;
import com.sysj.collector.core.provider.support.HttpUtilProvider;
import com.sysj.http.HttpUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 互动量中间件客户端（仅用于视频号非数字 id → 数字 mid）。
 *
 * <p>对照 auto-task-web {@code InteractCrawler.updateInteractData(..., isComplete=true)}：
 * 提交 {@code updateType=complete} 的「微信视频号互动量」任务，轮询结果取首个非空 {@code mid}。
 *
 * <p>鉴权账号固定走 {@link CommonConfig#interactCommentUid}/{@link CommonConfig#interactCommentUsername}
 * （默认 {@code comment-midder}），不与业务互动量共用，降低评论被互动量队列堵塞的风险。
 */
@Slf4j
final class InteractMidClient {

    private static final HttpUtil HTTP = HttpUtilProvider.apiClient();
    private static final int MAX_POLL_ATTEMPTS = 120;
    private static final long POLL_INTERVAL_MS = 1000L;
    private static final int ADD_TASK_MAX_RETRIES = 5;
    private static final long ADD_TASK_RETRY_INTERVAL_MS = 2000L;

    private InteractMidClient() {
    }

    /**
     * 通过全字段互动量更新解析数字 mid；失败返回 {@code null}。
     */
    static String resolveNumericMid(String url) {
        if (StringUtils.isBlank(url)) {
            return null;
        }
        if (StringUtils.isBlank(CommonConfig.interactApiUrl)) {
            log.warn("未配置 interact.apiUrl，无法解析视频号数字 mid, url={}", url);
            return null;
        }
        String uid = CommonConfig.interactCommentUid;
        String username = CommonConfig.interactCommentUsername;
        if (StringUtils.isAnyBlank(uid, username)) {
            log.warn("未配置 interact.comment.uid/username，无法解析视频号数字 mid, url={}", url);
            return null;
        }

        JSONObject created = insertTaskWithBusyRetry(url, uid, username);
        if (created == null) {
            return null;
        }
        Integer code = created.getInteger("code");
        if (!Integer.valueOf(200).equals(code)) {
            log.warn("互动量创建任务失败, url={} code={} body={}", url, code, created);
            return null;
        }
        String taskId = created.getString("data");
        if (StringUtils.isBlank(taskId)) {
            log.warn("互动量创建任务成功但无 taskId, url={} body={}", url, created);
            return null;
        }
        log.info("视频号 mid 解析任务已创建: url={} taskId={} user={}", url, taskId, username);
        return pollMid(taskId, uid, username, url);
    }

    private static JSONObject insertTaskWithBusyRetry(String url, String uid, String username) {
        int retries = 0;
        while (true) {
            JSONObject body = insertTask(url, uid, username);
            if (body == null || !Integer.valueOf(400).equals(body.getInteger("code"))) {
                return body;
            }
            if (retries >= ADD_TASK_MAX_RETRIES) {
                log.error("互动量服务持续繁忙(code=400)，已重试 {} 次，放弃: url={}", retries, url);
                return body;
            }
            retries++;
            log.warn("互动量服务繁忙(code=400)，{}ms 后第 {}/{} 次重试: url={}",
                    ADD_TASK_RETRY_INTERVAL_MS, retries, ADD_TASK_MAX_RETRIES, url);
            CommonTools.sleep(ADD_TASK_RETRY_INTERVAL_MS);
        }
    }

    private static JSONObject insertTask(String url, String uid, String username) {
        JSONObject params = new JSONObject();
        params.put("urlList", List.of(url));
        params.put("type", "微信视频号互动量");
        params.put("updateType", "complete");
        try {
            String apiUrl = CommonConfig.interactApiUrl + "addTask";
            String body = HTTP.postJsonString(apiUrl, params.toJSONString(), authHeaders(uid, username), false);
            return JSONObject.parseObject(body);
        } catch (Exception e) {
            log.error("创建互动量任务失败, url={}: {}", url, e.getMessage());
            return null;
        }
    }

    private static String pollMid(String taskId, String uid, String username, String url) {
        for (int attempt = 1; attempt <= MAX_POLL_ATTEMPTS; attempt++) {
            try {
                String apiUrl = CommonConfig.interactApiUrl + "getTaskInfo?taskId=" + taskId;
                String body = HTTP.getString(apiUrl, authHeaders(uid, username), false);
                JSONObject result = JSONObject.parseObject(body);
                if (result != null && Integer.valueOf(200).equals(result.getInteger("code"))) {
                    JSONArray data = result.getJSONArray("data");
                    if (data != null) {
                        String mid = null;
                        String status = null;
                        for (int i = 0; i < data.size(); i++) {
                            JSONObject row = data.getJSONObject(i);
                            if (row == null) {
                                continue;
                            }
                            status = row.getString("status");
                            if (StringUtils.isBlank(mid)) {
                                String candidate = row.getString("mid");
                                if (StringUtils.isNotBlank(candidate)) {
                                    mid = candidate.trim();
                                }
                            }
                        }
                        if (StringUtils.isNumeric(mid)) {
                            log.info("互动量解析出数字 mid={} url={} status={}", mid, url, status);
                            return mid;
                        }
                        log.warn("互动量任务完成但 mid 非数字: mid={} status={} url={}", mid, status, url);
                        return null;
                    }
                }
            } catch (Exception e) {
                log.warn("轮询互动量任务失败 attempt={}/{} taskId={}: {}",
                        attempt, MAX_POLL_ATTEMPTS, taskId, e.getMessage());
            }
            CommonTools.sleep(POLL_INTERVAL_MS);
        }
        log.warn("互动量任务轮询超时 taskId={} url={}", taskId, url);
        return null;
    }

    private static Map<String, String> authHeaders(String uid, String username) {
        long ts = System.currentTimeMillis();
        Map<String, String> header = new HashMap<>();
        header.put("user", username);
        header.put("token", DigestUtils.md5Hex(ts + "_" + uid));
        header.put("timestamp", String.valueOf(ts));
        return header;
    }
}
