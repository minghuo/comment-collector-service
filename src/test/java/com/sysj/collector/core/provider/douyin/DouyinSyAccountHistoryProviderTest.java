package com.sysj.collector.core.provider.douyin;

import com.sysj.collector.core.provider.support.UserInfoKeys;
import com.sysj.collector.model.AccountHistoryCollectRequest;
import com.sysj.collector.model.AccountHistoryItem;
import com.sysj.collector.model.CommonEntity;
import com.sysj.collector.model.CommonStatusEnum;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 抖音尚亿账号历史供应商的纯逻辑单测（不发 HTTP）。
 *
 * <p>覆盖：bean key、sec_user_id 解析优先级、翻页游标默认值、
 * {@link AccountHistoryItem#buildFromDouyin} 字段映射，以及
 * {@code max_cursor} 覆盖通用 cursor 的分页语义。
 */
@DisplayName("抖音-尚亿账号历史供应商")
class DouyinSyAccountHistoryProviderTest {

    private static final String SEC_UID = "MS4wLjABAAAAe6cnO6wkp9c-onOKNWD2sv-x4e61H4HHbRqNWgyZUD0";
    private static final String AWEME_ID = "7680437327253259057";

    private static final String SAMPLE_AWEME = """
            {
              "aweme_id": "%s",
              "desc": "样例作品：结束时间之后发布",
              "create_time": 1725600000,
              "author": {"uid": "987654321", "nickname": "样例账号", "sec_uid": "%s"},
              "video": {"cover": {"url_list": ["https://p3.douyinpic.com/cover.jpg"]},
                       "origin_cover": {"url_list": ["https://p3.douyinpic.com/origin.jpg"]}},
              "statistics": {"comment_count": 101, "digg_count": 2345, "share_count": 12}
            }
            """.formatted(AWEME_ID, SEC_UID);

    @Test
    @DisplayName("providerKey 与 Bean 名一致")
    void providerKey() {
        assertEquals("douyin_sy_account_history", new DouyinSyAccountHistoryProvider().providerKey());
        assertEquals(DouyinSyAccountHistoryProvider.PROVIDER_KEY,
                new DouyinSyAccountHistoryProvider().providerKey());
    }

    @Test
    @DisplayName("sec_user_id：主页 /user/{sec} 与 sec_uid= 查询参数")
    void extractSecUidFromUrl() {
        assertEquals(SEC_UID, DouyinSyAccountHistoryProvider.extractSecUid(
                "https://www.douyin.com/user/" + SEC_UID));
        assertEquals(SEC_UID, DouyinSyAccountHistoryProvider.extractSecUid(
                "https://www.douyin.com/user/" + SEC_UID + "?from_tab_name=main"));
        assertEquals(SEC_UID, DouyinSyAccountHistoryProvider.extractSecUid(
                "https://www.iesdouyin.com/share/user/" + SEC_UID + "?sec_uid=" + SEC_UID));
        assertNull(DouyinSyAccountHistoryProvider.extractSecUid(""));
        assertNull(DouyinSyAccountHistoryProvider.extractSecUid(null));
        assertNull(DouyinSyAccountHistoryProvider.extractSecUid("https://www.douyin.com/video/123"));
    }

    @Test
    @DisplayName("resolveSecUserId：extra.secUserId → sec_user_id → accountId → fromUrl")
    void resolveSecUserIdPriority() {
        assertEquals(SEC_UID, DouyinSyAccountHistoryProvider.resolveSecUserId(
                AccountHistoryCollectRequest.builder()
                        .fromUrl("https://www.douyin.com/user/" + SEC_UID)
                        .build(), Map.of()));

        assertEquals("FROM_ACCOUNT", DouyinSyAccountHistoryProvider.resolveSecUserId(
                AccountHistoryCollectRequest.builder()
                        .accountId("FROM_ACCOUNT")
                        .fromUrl("https://www.douyin.com/user/" + SEC_UID)
                        .build(), Map.of()));

        assertEquals("FROM_SNAKE", DouyinSyAccountHistoryProvider.resolveSecUserId(
                AccountHistoryCollectRequest.builder().accountId("FROM_ACCOUNT").build(),
                Map.of("sec_user_id", "FROM_SNAKE")));

        assertEquals("FROM_CAMEL", DouyinSyAccountHistoryProvider.resolveSecUserId(
                AccountHistoryCollectRequest.builder().accountId("FROM_ACCOUNT").build(),
                Map.of(UserInfoKeys.SEC_USER_ID, "FROM_CAMEL", "sec_user_id", "FROM_SNAKE")));

        // accountId 误传整段主页链接时仍能抽出 sec_uid
        assertEquals(SEC_UID, DouyinSyAccountHistoryProvider.resolveSecUserId(
                AccountHistoryCollectRequest.builder()
                        .accountId("https://www.douyin.com/user/" + SEC_UID + "?x=1")
                        .build(), Map.of()));

        assertNull(DouyinSyAccountHistoryProvider.resolveSecUserId(
                AccountHistoryCollectRequest.builder().build(), Map.of()));
    }

    @Test
    @DisplayName("resolveCursor：cursor / max_cursor，缺省为 0")
    void resolveCursorDefaults() {
        assertEquals("0", DouyinSyAccountHistoryProvider.resolveCursor(Map.of()));
        assertEquals("0", DouyinSyAccountHistoryProvider.resolveCursor(null));
        assertEquals("111", DouyinSyAccountHistoryProvider.resolveCursor(Map.of("cursor", "111")));
        assertEquals("222", DouyinSyAccountHistoryProvider.resolveCursor(Map.of("max_cursor", "222")));
        assertEquals("111", DouyinSyAccountHistoryProvider.resolveCursor(
                Map.of("cursor", "111", "max_cursor", "222")));
    }

    @Test
    @DisplayName("作品映射：aweme_id / 秒级时间 / 封面 / 互动数 / 固定 video 类型")
    void awemeMapping() {
        AccountHistoryItem item = AccountHistoryItem.buildFromDouyin(SAMPLE_AWEME);

        assertEquals(AWEME_ID, item.getItemId());
        assertEquals("987654321", item.getAccountId());
        assertEquals("样例账号", item.getAccountName());
        assertEquals("样例作品：结束时间之后发布", item.getTitle());
        assertEquals("样例作品：结束时间之后发布", item.getSummary());
        assertEquals("https://www.douyin.com/video/" + AWEME_ID, item.getUrl());
        assertEquals("https://p3.douyinpic.com/cover.jpg", item.getCoverUrl());
        assertEquals("video", item.getItemType());
        assertEquals(1725600000000L, item.getPublishTime(), "秒级 create_time 转毫秒");
        assertEquals(101L, item.getCommentCount());
        assertEquals(2345L, item.getDiggCount());
        assertEquals(12L, item.getRepostCount());
    }

    @Test
    @DisplayName("分页：has_more + max_cursor 才续翻；通用 $.cursor 不抢键")
    void applyPagingUsesMaxCursor() {
        CommonEntity<AccountHistoryItem> entity = CommonEntity.<AccountHistoryItem>builder()
                .status(CommonStatusEnum.STATUS_SUCCESS)
                .dataList(List.of(AccountHistoryItem.builder().itemId(AWEME_ID).build()))
                .haseMore(true)
                .nextUrl("wrong-generic-cursor")
                .build();

        String body = """
                {"code":200,"data":{"cursor":"wrong","max_cursor":"9876543210","has_more":1,
                 "aweme_list":[{"aweme_id":"%s"}]}}
                """.formatted(AWEME_ID);

        DouyinSyAccountHistoryProvider.applyPaging(entity, body);
        assertTrue(Boolean.TRUE.equals(entity.getHaseMore()));
        assertEquals("9876543210", entity.getNextUrl());

        String endBody = """
                {"code":200,"data":{"max_cursor":"9876543210","has_more":0,"aweme_list":[]}}
                """;
        DouyinSyAccountHistoryProvider.applyPaging(entity, endBody);
        assertFalse(Boolean.TRUE.equals(entity.getHaseMore()));
        assertNull(entity.getNextUrl());
    }
}
