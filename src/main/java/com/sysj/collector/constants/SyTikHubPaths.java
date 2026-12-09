package com.sysj.collector.constants;

/**
 * TikHub 文档接口路径（经尚亿 {@code /api/v1/common/} 代理调用）。
 *
 * <p>路径取自 TikHub OpenAPI；微信评论已有专用尚亿路径（{@code wechat_sy}/{@code wechat_video_sy}），
 * 此处只列「评论补缺 + 账号历史 + 用户信息」所需条目。
 */
public final class SyTikHubPaths {

    private SyTikHubPaths() {
    }

    // ── 抖音 App V3 ──────────────────────────────────────────────────────────
    public static final String DOUYIN_COMMENTS = "api/v1/douyin/app/v3/fetch_video_comments";
    public static final String DOUYIN_COMMENT_REPLIES = "api/v1/douyin/app/v3/fetch_video_comment_replies";
    public static final String DOUYIN_USER_POSTS = "api/v1/douyin/app/v3/fetch_user_post_videos";
    public static final String DOUYIN_USER_PROFILE = "api/v1/douyin/app/v3/handler_user_profile";

    // ── 小红书 App V2 ────────────────────────────────────────────────────────
    public static final String XHS_COMMENTS = "api/v1/xiaohongshu/app_v2/get_note_comments";
    public static final String XHS_SUB_COMMENTS = "api/v1/xiaohongshu/app_v2/get_note_sub_comments";
    public static final String XHS_USER_POSTS = "api/v1/xiaohongshu/app_v2/get_user_posted_notes";
    public static final String XHS_USER_INFO = "api/v1/xiaohongshu/app_v2/get_user_info";

    // ── 快手 App ─────────────────────────────────────────────────────────────
    public static final String KUAISHOU_COMMENTS = "api/v1/kuaishou/app/fetch_video_comment";
    public static final String KUAISHOU_SUB_COMMENTS = "api/v1/kuaishou/app/fetch_video_sub_comments";
    public static final String KUAISHOU_USER_POSTS = "api/v1/kuaishou/app/fetch_user_post_v2";
    public static final String KUAISHOU_USER_INFO = "api/v1/kuaishou/app/fetch_one_user_v2";

    // ── B站 App ──────────────────────────────────────────────────────────────
    public static final String BILI_COMMENTS = "api/v1/bilibili/app/fetch_video_comments";
    public static final String BILI_REPLY_DETAIL = "api/v1/bilibili/app/fetch_reply_detail";
    public static final String BILI_USER_VIDEOS = "api/v1/bilibili/app/fetch_user_videos";
    public static final String BILI_USER_INFO = "api/v1/bilibili/app/fetch_user_info";

    // ── 知乎 Web ─────────────────────────────────────────────────────────────
    public static final String ZHIHU_COMMENTS = "api/v1/zhihu/web/fetch_comment_v5";
    public static final String ZHIHU_SUB_COMMENTS = "api/v1/zhihu/web/fetch_sub_comment_v5";
    public static final String ZHIHU_USER_ANSWERS = "api/v1/zhihu/web/fetch_user_answers";
    public static final String ZHIHU_USER_INFO = "api/v1/zhihu/web/fetch_user_info";

    // ── 微信视频号 V2（POST）────────────────────────────────────────────────
    public static final String WECHAT_CHANNELS_USER_VIDEOS = "api/v1/wechat_channels/v2/fetch_user_videos";
    public static final String WECHAT_CHANNELS_USER_PROFILE = "api/v1/wechat_channels/v2/fetch_user_profile";

    // ── 微信公众号 V2（POST）────────────────────────────────────────────────
    public static final String WECHAT_MP_ACCOUNT_ARTICLES = "api/v1/wechat_mp/v2/fetch_account_articles";
    public static final String WECHAT_MP_ACCOUNT_PROFILE = "api/v1/wechat_mp/v2/fetch_account_profile";
}
