package com.sysj.collector.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 用户信息采集结果。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserInfoCollectResult {

    private boolean success;
    private String providerUsed;
    private String taskId;
    private List<UserInfo> items;
    private String errorMessage;

    public static UserInfoCollectResult failed(String message) {
        return UserInfoCollectResult.builder()
                .success(false)
                .errorMessage(message)
                .items(List.of())
                .build();
    }

    /** 复用任务编排契约。 */
    public CommentCollectResult toCommentCollectResult() {
        return CommentCollectResult.builder()
                .success(success)
                .providerUsed(providerUsed)
                .taskId(taskId)
                .errorMessage(errorMessage)
                .hasMore(false)
                .comments(List.of())
                .build();
    }
}
