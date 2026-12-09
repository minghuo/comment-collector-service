package com.sysj.collector.domain.document;

import com.sysj.collector.model.UserInfo;
import lombok.Data;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.Map;

/**
 * 用户信息结果文档（集合 {@code user_info}）。
 *
 * <p>业务主键：{@code taskId-platformCode-userId}，同任务重复拉取同一用户时 upsert 覆盖。
 */
@Data
@Document(collection = "user_info")
@CompoundIndexes({
        @CompoundIndex(name = "idx_task_insert", def = "{'task_id': 1, 'insert_time': -1}"),
        @CompoundIndex(name = "idx_task_user", def = "{'task_id': 1, 'user_id': 1}")
})
public class UserInfoDoc {

    @Id
    private String id;
    private String taskId;
    private String subTaskId;
    private String platformCode;
    private String providerKey;
    private String userId;
    private String secUserId;
    private String uniqueId;
    private String nickname;
    private String signature;
    private String avatarUrl;
    private String gender;
    private Long followerCount;
    private Long followingCount;
    private Long awemeCount;
    private String ipLocation;
    private String fromUrl;
    private long insertTime;
    private Map<String, Object> extra;

    public static UserInfoDoc from(String platformCode, String providerKey, String taskId,
                                   String subTaskId, String fromUrl, UserInfo item) {
        UserInfoDoc doc = new UserInfoDoc();
        doc.setTaskId(taskId);
        doc.setSubTaskId(subTaskId);
        doc.setPlatformCode(platformCode);
        doc.setProviderKey(providerKey);
        String uid = firstId(item.getUserId(), item.getSecUserId(), item.getUniqueId());
        doc.setUserId(StringUtils.isNotBlank(item.getUserId()) ? item.getUserId() : uid);
        doc.setSecUserId(item.getSecUserId());
        doc.setUniqueId(item.getUniqueId());
        doc.setNickname(item.getNickname());
        doc.setSignature(item.getSignature());
        doc.setAvatarUrl(item.getAvatarUrl());
        doc.setGender(item.getGender());
        doc.setFollowerCount(item.getFollowerCount());
        doc.setFollowingCount(item.getFollowingCount());
        doc.setAwemeCount(item.getAwemeCount());
        doc.setIpLocation(item.getIpLocation());
        doc.setFromUrl(fromUrl);
        doc.setInsertTime(item.getInsertTime() > 0 ? item.getInsertTime() : System.currentTimeMillis());
        doc.setExtra(item.getExtra());
        doc.setId(taskId + "-" + platformCode + "-" + uid);
        return doc;
    }

    private static String firstId(String... candidates) {
        if (candidates != null) {
            for (String c : candidates) {
                if (c != null && !c.isBlank()) {
                    return c.trim();
                }
            }
        }
        return "unknown";
    }
}
