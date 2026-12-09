package com.sysj.collector.model;

import com.bewilder.parser.CommonParser;
import com.bewilder.tools.CommonTools;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.commons.lang3.StringUtils;

import java.util.HashMap;
import java.util.Map;

/**
 * 平台用户资料快照（「更新用户信息」采集结果条目）。
 *
 * <p>字段按跨平台最小公共集归一；平台特有字段进 {@link #extra}。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserInfo {

    /** 平台内用户唯一标识（uid / user_id / mid / url_token 等）。 */
    private String userId;

    /** 抖音 sec_uid、视频号 username 等第二标识。 */
    private String secUserId;

    /** 对外展示号（抖音号 / 快手号等）。 */
    private String uniqueId;

    private String nickname;

    private String signature;

    private String avatarUrl;

    private String gender;

    private Long followerCount;

    private Long followingCount;

    private Long awemeCount;

    private String ipLocation;

    private long insertTime;

    private Map<String, Object> extra;

    // ── 各平台解析 ─────────────────────────────────────────────────────────

    /** 抖音 App V3 {@code handler_user_profile} 内层 user 对象。 */
    public static UserInfo buildFromDouyin(String dataStr) {
        String user = firstObject(dataStr, "$.user", "$.user_info", "$");
        return UserInfo.builder()
                .userId(firstNonBlank(user, "$.uid", "$.id"))
                .secUserId(firstNonBlank(user, "$.sec_uid", "$.sec_user_id"))
                .uniqueId(firstNonBlank(user, "$.unique_id", "$.short_id"))
                .nickname(firstNonBlank(user, "$.nickname", "$.nick_name"))
                .signature(firstNonBlank(user, "$.signature", "$.desc"))
                .avatarUrl(firstNonBlank(user, "$.avatar_larger.url_list[0]",
                        "$.avatar_thumb.url_list[0]", "$.avatar_url"))
                .gender(genderText(firstNonBlank(user, "$.gender")))
                .followerCount(longOrNull(firstNonBlank(user, "$.follower_count", "$.mplatform_followers_count")))
                .followingCount(longOrNull(firstNonBlank(user, "$.following_count")))
                .awemeCount(longOrNull(firstNonBlank(user, "$.aweme_count", "$.dongtai_count")))
                .ipLocation(firstNonBlank(user, "$.ip_location", "$.ip_label"))
                .insertTime(System.currentTimeMillis())
                .extra(Map.of("rawKeys", "douyin"))
                .build();
    }

    /** 小红书 App V2 {@code get_user_info}。 */
    public static UserInfo buildFromXhs(String dataStr) {
        String user = firstObject(dataStr, "$.data", "$.user", "$");
        return UserInfo.builder()
                .userId(firstNonBlank(user, "$.user_id", "$.userid", "$.id"))
                .uniqueId(firstNonBlank(user, "$.red_id", "$.redId"))
                .nickname(firstNonBlank(user, "$.nickname", "$.nick_name", "$.name"))
                .signature(firstNonBlank(user, "$.desc", "$.signature"))
                .avatarUrl(firstNonBlank(user, "$.imageb", "$.images", "$.avatar"))
                .gender(firstNonBlank(user, "$.gender"))
                .followerCount(longOrNull(firstNonBlank(user, "$.fans", "$.fans_count", "$.follower_count")))
                .followingCount(longOrNull(firstNonBlank(user, "$.follows", "$.follow_count", "$.following_count")))
                .awemeCount(longOrNull(firstNonBlank(user, "$.notes", "$.note_count", "$.ndiscovery")))
                .insertTime(System.currentTimeMillis())
                .extra(simpleExtra("xhs", user))
                .build();
    }

    /** 快手 {@code fetch_one_user_v2}。 */
    public static UserInfo buildFromKuaishou(String dataStr) {
        String user = firstObject(dataStr, "$.userProfile.profile", "$.userProfile", "$.user", "$.data", "$");
        return UserInfo.builder()
                .userId(firstNonBlank(user, "$.user_id", "$.userId", "$.id"))
                .uniqueId(firstNonBlank(user, "$.kwaiId", "$.kwai_id", "$.eid"))
                .nickname(firstNonBlank(user, "$.user_name", "$.userName", "$.name"))
                .signature(firstNonBlank(user, "$.user_text", "$.userText", "$.signature"))
                .avatarUrl(firstNonBlank(user, "$.headurl", "$.headUrl", "$.avatar"))
                .gender(firstNonBlank(user, "$.user_sex", "$.gender"))
                .followerCount(longOrNull(firstNonBlank(user, "$.fan", "$.fanCount", "$.follower_count")))
                .followingCount(longOrNull(firstNonBlank(user, "$.follow", "$.followCount")))
                .awemeCount(longOrNull(firstNonBlank(user, "$.photo_count", "$.photoCount")))
                .insertTime(System.currentTimeMillis())
                .extra(simpleExtra("kuaishou", user))
                .build();
    }

    /** B站 {@code fetch_user_info}。 */
    public static UserInfo buildFromBilibili(String dataStr) {
        String user = firstObject(dataStr, "$.card", "$.data.card", "$.data", "$");
        return UserInfo.builder()
                .userId(firstNonBlank(user, "$.mid", "$.uid", "$.id"))
                .nickname(firstNonBlank(user, "$.name", "$.uname"))
                .signature(firstNonBlank(user, "$.sign", "$.description"))
                .avatarUrl(firstNonBlank(user, "$.face", "$.avatar"))
                .gender(firstNonBlank(user, "$.sex"))
                .followerCount(longOrNull(firstNonBlank(user, "$.fans", "$.follower")))
                .followingCount(longOrNull(firstNonBlank(user, "$.attention", "$.following")))
                .awemeCount(longOrNull(firstNonBlank(user, "$.archive_count", "$.archive")))
                .insertTime(System.currentTimeMillis())
                .extra(simpleExtra("bilibili", user))
                .build();
    }

    /** 知乎 {@code fetch_user_info}。 */
    public static UserInfo buildFromZhihu(String dataStr) {
        String user = firstObject(dataStr, "$.data", "$");
        return UserInfo.builder()
                .userId(firstNonBlank(user, "$.id", "$.uid", "$.user_id"))
                .uniqueId(firstNonBlank(user, "$.url_token", "$.urlToken"))
                .nickname(firstNonBlank(user, "$.name", "$.fullname"))
                .signature(firstNonBlank(user, "$.headline", "$.description", "$.bio"))
                .avatarUrl(firstNonBlank(user, "$.avatar_url", "$.avatarUrl"))
                .gender(firstNonBlank(user, "$.gender"))
                .followerCount(longOrNull(firstNonBlank(user, "$.follower_count", "$.followerCount")))
                .followingCount(longOrNull(firstNonBlank(user, "$.following_count", "$.followingCount")))
                .awemeCount(longOrNull(firstNonBlank(user, "$.answer_count", "$.answerCount", "$.articles_count")))
                .insertTime(System.currentTimeMillis())
                .extra(simpleExtra("zhihu", user))
                .build();
    }

    /** 微信公众号 {@code fetch_account_profile}。 */
    public static UserInfo buildFromWechatMp(String dataStr) {
        String user = firstObject(dataStr, "$.data", "$");
        return UserInfo.builder()
                .userId(firstNonBlank(user, "$.username", "$.user_name", "$.biz"))
                .uniqueId(firstNonBlank(user, "$.username", "$.user_name"))
                .nickname(firstNonBlank(user, "$.nick_name", "$.nickname", "$.name"))
                .signature(firstNonBlank(user, "$.signature", "$.desc"))
                .avatarUrl(firstNonBlank(user, "$.round_head_img", "$.head_img", "$.avatar"))
                .insertTime(System.currentTimeMillis())
                .extra(simpleExtra("wechat", user))
                .build();
    }

    /** 微信视频号 {@code fetch_user_profile}。 */
    public static UserInfo buildFromWechatChannels(String dataStr) {
        String user = firstObject(dataStr, "$.data", "$.contact", "$");
        return UserInfo.builder()
                .userId(firstNonBlank(user, "$.username", "$.userName", "$.finderUsername"))
                .uniqueId(firstNonBlank(user, "$.username", "$.userName"))
                .nickname(firstNonBlank(user, "$.nickname", "$.nickName"))
                .signature(firstNonBlank(user, "$.signature", "$.authProfession", "$.introduction"))
                .avatarUrl(firstNonBlank(user, "$.headUrl", "$.head_url", "$.avatar"))
                .followerCount(longOrNull(firstNonBlank(user, "$.fansCount", "$.fans_count")))
                .insertTime(System.currentTimeMillis())
                .extra(simpleExtra("wechat_video", user))
                .build();
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private static String firstObject(String json, String... paths) {
        for (String path : paths) {
            String v = CommonParser.getJsonPathOne(json, path);
            if (StringUtils.isNotBlank(v) && v.trim().startsWith("{")) {
                return v;
            }
        }
        return json;
    }

    private static String firstNonBlank(String json, String... paths) {
        for (String path : paths) {
            String v = CommonParser.getJsonPathOne(json, path);
            if (StringUtils.isNotBlank(v) && !"null".equalsIgnoreCase(v)) {
                return v;
            }
        }
        return null;
    }

    private static Long longOrNull(String s) {
        if (StringUtils.isBlank(s) || "null".equalsIgnoreCase(s)) {
            return null;
        }
        Long n = CommonTools.stringToLong(s);
        return n != null && n >= 0 ? n : null;
    }

    private static String genderText(String code) {
        if (StringUtils.isBlank(code)) {
            return null;
        }
        return switch (code.trim()) {
            case "1" -> "男";
            case "2" -> "女";
            case "0" -> "未知";
            default -> code;
        };
    }

    private static Map<String, Object> simpleExtra(String platform, String raw) {
        Map<String, Object> extra = new HashMap<>();
        extra.put("platform", platform);
        if (StringUtils.isNotBlank(raw) && raw.length() <= 4000) {
            extra.put("snippet", raw.substring(0, Math.min(raw.length(), 500)));
        }
        return extra;
    }
}
