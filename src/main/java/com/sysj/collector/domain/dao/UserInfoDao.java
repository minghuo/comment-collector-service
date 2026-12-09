package com.sysj.collector.domain.dao;

import com.sysj.collector.domain.document.UserInfoDoc;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;

/** 用户信息结果 DAO（集合 {@code user_info}）。 */
@Slf4j
@Component
public class UserInfoDao {

    @Resource
    private MongoTemplate mongoTemplate;

    public int saveAll(List<UserInfoDoc> docs) {
        if (docs == null || docs.isEmpty()) {
            return 0;
        }
        try {
            BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, UserInfoDoc.class);
            for (UserInfoDoc doc : docs) {
                ops.replaceOne(new Query(Criteria.where("_id").is(doc.getId())), doc,
                        FindAndReplaceOptions.options().upsert());
            }
            com.mongodb.bulk.BulkWriteResult result = ops.execute();
            return (int) (result.getUpserts().size() + result.getModifiedCount());
        } catch (Exception e) {
            log.warn("用户信息批量 upsert 失败，退化为逐条 save: size={} error={}", docs.size(), e.getMessage());
            int saved = 0;
            for (UserInfoDoc doc : docs) {
                try {
                    mongoTemplate.save(doc);
                    saved++;
                } catch (Exception ex) {
                    log.error("保存用户信息失败: id={} error={}", doc.getId(), ex.getMessage());
                }
            }
            return saved;
        }
    }

    public List<UserInfoDoc> pageByTaskId(String taskId, String userId, int page, int size) {
        Criteria criteria = Criteria.where("taskId").is(taskId);
        if (StringUtils.hasText(userId)) {
            criteria = criteria.and("userId").is(userId);
        }
        Query query = new Query(criteria);
        query.with(Sort.by(Sort.Order.desc("insertTime")));
        query.skip((long) (Math.max(page, 1) - 1) * size);
        query.limit(size);
        return mongoTemplate.find(query, UserInfoDoc.class);
    }

    public long countByTaskId(String taskId, String userId) {
        Criteria criteria = Criteria.where("taskId").is(taskId);
        if (StringUtils.hasText(userId)) {
            criteria = criteria.and("userId").is(userId);
        }
        return mongoTemplate.count(new Query(criteria), UserInfoDoc.class);
    }
}
