package com.sysj.collector.domain.document;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * 子任务文档。
 *
 * <p>集合：{@code sub_task}
 *
 * <p>每个子任务对应主任务中的一个采集链接，由具体供应商执行。
 * 支持重试、供应商切换、优先级动态提升（防饥饿）。
 */
@Data
@Document(collection = "sub_task")
@CompoundIndexes({
        // 同一主任务 + 链接 + 翻页深度唯一（幂等去重的落库兜底；建任务时已先去重）。
        // 必须带 page_count：自动翻页续采子任务刻意复用父链接、只递增 page_count（1=首次提交，2+=续采），
        // 少了这一列会让第一条续采子任务就撞唯一键（修 R4，详见 db/init-comment-collector.js）。
        // 注意 def 字符串不经过命名策略，必须写落库名
        @CompoundIndex(name = "idx_master_link_page_unique",
                def = "{'master_task_id': 1, 'link': 1, 'page_count': 1}", unique = true)
})
public class SubTask {

    @Id
    private String id;

    /** 所属主任务ID */
    @Indexed
    private String masterTaskId;

    /** 采集链接 */
    private String link;

    /** 当前供应商Key */
    private String providerKey;

    /** 子任务状态：PENDING / RUNNING / RETRYING / SUCCESS / FAILED */
    private String status;

    /** 任务优先级（继承用户等级配置，越小越优先） */
    private int priority;

    /** 优先级提升计数（防饥饿：等待超时后递增） */
    private int agingCount;

    /** 当前重试次数 */
    private int retryCount;

    /** 最大重试次数（从供应商配置继承） */
    private int maxRetry;

    /** 已尝试过的供应商列表（JSON数组字符串），用于供应商切换 */
    private String attemptedProviders;

    /**
     * 自动翻页深度：1 = 首次提交，2+ = 续采第 N-1 轮。
     *
     * <p>续采子任务由框架在 {@code hasMore=true} 时自动创建（见 {@code TaskManagementService}），
     * 深度达到 {@code collector.task.auto-paging.max-pages} 后不再续采。
     */
    private int pageCount;

    /**
     * 本子任务请求下一页所用的游标值（翻页深度 &gt; 1 时非空）。
     *
     * <p>游标类平台（微博 maxId / B站与小红书 cursor / 微信 buffer）存平台返回的下一页游标；
     * 页码类平台（抖音/头条）存页码数字串。同时用于"游标未前进"的防死循环判定。
     */
    private String pageCursor;

    /**
     * Golaxy 瞬时失败同游标软续采累计次数。
     *
     * <p>正常前进续采时重置为 0；软续采子任务 = 父任务值 + 1。
     * 达到 {@code collector.task.auto-paging.sticky-max-retries} 后不再软续采，落 FAILED。
     */
    private int stickyRetryCount;

    /** 执行结果（JSON字符串） */
    private String result;

    /** 错误信息 */
    private String errorMessage;

    /** 下次执行时间（重退避后设置） */
    private Instant nextExecuteTime;

    /** 创建时间 */
    private Instant createTime;

    /** 开始时间 */
    private Instant startTime;

    /** 完成时间 */
    private Instant completeTime;

    /** 更新时间 */
    private Instant updateTime;

    /**
     * 执行租约持有者（消费者名）。配合 {@link #leaseToken} 实现 fencing：
     * 他实例 XCLAIM 后 steal 会抬高 token，旧持有者的续租/终态写入全部失败。
     */
    private String leaseOwner;

    /** 执行租约代数；每次 steal/acquire 递增。 */
    private long leaseToken;

    /** 租约过期时刻；心跳续租延长。过期后 orphan/其他消费者可合法接管。 */
    private Instant leaseExpireAt;

    /**
     * 获取有效优先级（基础优先级 + 等待提升）。
     */
    public int getEffectivePriority() {
        return this.priority - (this.agingCount * 10); // 提升数值 = 等待次数×10，数值越小优先级越高
    }
}
