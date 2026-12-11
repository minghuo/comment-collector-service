package com.sysj.collector.core.provider.xhs;

import com.sysj.collector.core.provider.support.AccountHistoryKeys;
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
 * 小红书尚亿账号历史供应商的纯逻辑单测（不发 HTTP）。
 *
 * <p>覆盖：bean key、userId 解析优先级、末条 note.cursor 翻页语义，
 * 以及 TikHub 嵌套 {@code data.data.notes} 与本地 note_card 字段映射共用
 * {@link AccountHistoryItem#buildFromXhs}。
 */
@DisplayName("小红书-尚亿账号历史供应商")
class XhsSyAccountHistoryProviderTest {

    private static final String USER_ID = "5f992c3d0000000001007b5b";
    private static final String NOTE_ID = "6aeaf8fc000000000e00e2c4";
    private static final String NEXT_CURSOR = "6aeaf8fc000000000e00e2c5";

    private static final String SAMPLE_NOTE = """
            {
              "id": "%s",
              "cursor": "%s",
              "note_card": {
                "type": "normal",
                "display_title": "周末去哪儿",
                "desc": "一条笔记正文",
                "time": 1725600000,
                "user": {"user_id": "%s", "nickname": "小明"},
                "cover": {"url_default": "https://sns-img.example/cover.jpg"},
                "interact_info": {"comment_count": "5", "liked_count": "10", "share_count": "2"}
              }
            }
            """.formatted(NOTE_ID, NEXT_CURSOR, USER_ID);

    @Test
    @DisplayName("providerKey 与 Bean 名一致")
    void providerKey() {
        assertEquals("xhs_sy_account_history", new XhsSyAccountHistoryProvider().providerKey());
        assertEquals(XhsSyAccountHistoryProvider.PROVIDER_KEY,
                new XhsSyAccountHistoryProvider().providerKey());
    }

    @Test
    @DisplayName("userId：主页 /user/profile/{24hex}，过短/空值返回 null")
    void extractUserIdFromUrl() {
        assertEquals(USER_ID, XhsSyAccountHistoryProvider.extractUserId(
                "https://www.xiaohongshu.com/user/profile/" + USER_ID));
        assertEquals(USER_ID, XhsSyAccountHistoryProvider.extractUserId(
                "https://www.xiaohongshu.com/user/profile/" + USER_ID
                        + "?xsec_token=ABC&xsec_source=pc_user"));
        assertNull(XhsSyAccountHistoryProvider.extractUserId(
                "https://www.xiaohongshu.com/user/profile/tooshort"));
        assertNull(XhsSyAccountHistoryProvider.extractUserId(""));
        assertNull(XhsSyAccountHistoryProvider.extractUserId(null));
    }

    @Test
    @DisplayName("resolveUserId：extra.accountId → accountId → fromUrl；链接形态可再提取")
    void resolveUserIdPriority() {
        assertEquals(USER_ID, XhsSyAccountHistoryProvider.resolveUserId(
                AccountHistoryCollectRequest.builder()
                        .fromUrl("https://www.xiaohongshu.com/user/profile/" + USER_ID)
                        .build(), Map.of()));

        assertEquals("FROM_ACCOUNT", XhsSyAccountHistoryProvider.resolveUserId(
                AccountHistoryCollectRequest.builder()
                        .accountId("FROM_ACCOUNT")
                        .fromUrl("https://www.xiaohongshu.com/user/profile/" + USER_ID)
                        .build(), Map.of()));

        assertEquals("FROM_EXTRA", XhsSyAccountHistoryProvider.resolveUserId(
                AccountHistoryCollectRequest.builder().accountId("FROM_ACCOUNT").build(),
                Map.of(AccountHistoryKeys.ACCOUNT_ID, "FROM_EXTRA")));

        assertEquals(USER_ID, XhsSyAccountHistoryProvider.resolveUserId(
                AccountHistoryCollectRequest.builder()
                        .accountId("https://www.xiaohongshu.com/user/profile/" + USER_ID + "?x=1")
                        .build(), Map.of()));

        assertNull(XhsSyAccountHistoryProvider.resolveUserId(
                AccountHistoryCollectRequest.builder().build(), Map.of()));
    }

    @Test
    @DisplayName("末条游标：优先 notes[-1].cursor，回退 id；空列表走通用 cursor")
    void lastNoteCursor() {
        String nested = """
                {"code":200,"data":{"data":{"notes":[
                  {"id":"n1","cursor":"c1"},
                  {"id":"%s","cursor":"%s"}
                ]}}}
                """.formatted(NOTE_ID, NEXT_CURSOR);
        assertEquals(NEXT_CURSOR, XhsSyAccountHistoryProvider.lastNoteCursor(nested));

        String flatNotes = """
                {"data":{"notes":[{"note_id":"n1"},{"note_id":"%s"}]}}
                """.formatted(NOTE_ID);
        assertEquals(NOTE_ID, XhsSyAccountHistoryProvider.lastNoteCursor(flatNotes));

        String topCursorOnly = "{\"data\":{\"cursor\":\"TOP_CURSOR\",\"notes\":[]}}";
        assertEquals("TOP_CURSOR", XhsSyAccountHistoryProvider.lastNoteCursor(topCursorOnly));
    }

    @Test
    @DisplayName("分页：末条 cursor 与当前相同或无列表 → 停止；有 has_more 或新 cursor → 续翻")
    void applyPagingUsesLastNoteCursor() {
        CommonEntity<AccountHistoryItem> entity = CommonEntity.<AccountHistoryItem>builder()
                .status(CommonStatusEnum.STATUS_SUCCESS)
                .dataList(List.of(AccountHistoryItem.builder().itemId(NOTE_ID).build()))
                .build();

        String moreBody = """
                {"code":200,"data":{"data":{"notes":[
                  {"id":"%s","cursor":"%s"}
                ]},"has_more":true}}
                """.formatted(NOTE_ID, NEXT_CURSOR);
        XhsSyAccountHistoryProvider.applyPaging(entity, moreBody, "");
        assertTrue(Boolean.TRUE.equals(entity.getHaseMore()));
        assertEquals(NEXT_CURSOR, entity.getNextUrl());

        // has_more 缺失时：末条 cursor 与当前相同 → 停止（避免死循环）
        String sameCursorBody = """
                {"code":200,"data":{"data":{"notes":[
                  {"id":"%s","cursor":"%s"}
                ]}}}
                """.formatted(NOTE_ID, NEXT_CURSOR);
        XhsSyAccountHistoryProvider.applyPaging(entity, sameCursorBody, NEXT_CURSOR);
        assertFalse(Boolean.TRUE.equals(entity.getHaseMore()));
        assertNull(entity.getNextUrl());

        // 显式 has_more=true 时即使 cursor 未变也继续（上游权威）
        XhsSyAccountHistoryProvider.applyPaging(entity, moreBody, NEXT_CURSOR);
        assertTrue(Boolean.TRUE.equals(entity.getHaseMore()));
        assertEquals(NEXT_CURSOR, entity.getNextUrl());

        CommonEntity<AccountHistoryItem> empty = CommonEntity.<AccountHistoryItem>builder()
                .status(CommonStatusEnum.STATUS_SUCCESS)
                .dataList(List.of())
                .build();
        String emptyNotes = "{\"data\":{\"data\":{\"notes\":[]},\"has_more\":false}}";
        XhsSyAccountHistoryProvider.applyPaging(empty, emptyNotes, "");
        assertFalse(Boolean.TRUE.equals(empty.getHaseMore()));
        assertNull(empty.getNextUrl());
    }

    @Test
    @DisplayName("作品映射：尚亿/本地共用 buildFromXhs（note_card + cursor）")
    void noteMappingSharedWithLocal() {
        AccountHistoryItem item = AccountHistoryItem.buildFromXhs(SAMPLE_NOTE);

        assertEquals(NOTE_ID, item.getItemId());
        assertEquals(USER_ID, item.getAccountId());
        assertEquals("小明", item.getAccountName());
        assertEquals("周末去哪儿", item.getTitle());
        assertEquals("一条笔记正文", item.getSummary());
        assertEquals("https://www.xiaohongshu.com/explore/" + NOTE_ID, item.getUrl());
        assertEquals("https://sns-img.example/cover.jpg", item.getCoverUrl());
        assertEquals("note", item.getItemType());
        assertEquals(1725600000000L, item.getPublishTime());
        assertEquals(5L, item.getCommentCount());
        assertEquals(10L, item.getDiggCount());
        assertEquals(2L, item.getRepostCount());
    }
}
