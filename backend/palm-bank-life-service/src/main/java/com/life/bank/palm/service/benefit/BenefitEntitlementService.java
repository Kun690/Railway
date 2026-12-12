package com.life.bank.palm.service.benefit;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.common.utils.CheckUtil;
import com.life.bank.palm.dao.benefit.mapper.UserAiEntitlementMapper;
import com.life.bank.palm.dao.benefit.pojo.UserAiEntitlementPO;
import com.life.bank.palm.service.benefit.bo.BenefitEntitlementBO;
import com.life.bank.palm.service.benefit.bo.BenefitEntitlementSummaryBO;
import com.life.bank.palm.service.benefit.config.BenefitEntitlementProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

@Service
public class BenefitEntitlementService {

    private static final int EXPIRED_STATUS = 3;

    private final UserAiEntitlementMapper entitlementMapper;
    private final BenefitEntitlementProperties properties;

    public BenefitEntitlementService(UserAiEntitlementMapper entitlementMapper,
                                     BenefitEntitlementProperties properties) {
        this.entitlementMapper = entitlementMapper;
        this.properties = properties;
    }

    /**
     * 并发请求使用条件 UPDATE 竞争额度；失败后重新选择可用额度，绝不先读后写。
     */
    @Transactional(rollbackFor = Exception.class)
    public void consumeOne(Integer userId) {
        consume(userId, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public void consumeInProject(Integer userId, int project) {
        consume(userId, project);
    }

    private void consume(Integer userId, Integer project) {
        validateUser(userId);
        for (int attempt = 0; attempt < properties.getConsumeRetryTimes(); attempt++) {
            Date now = new Date();
            UserAiEntitlementPO entitlement = project == null ? entitlementMapper.selectNextConsumable(userId, now)
                    : entitlementMapper.nextInProject(userId, project, now);
            if (entitlement == null) {
                throw new CommonBizException("AI 可用额度不足，请先领取权益");
            }
            if (entitlementMapper.consumeOne(entitlement.getId(), now) == 1) {
                return;
            }
        }
        throw new CommonBizException("额度扣减冲突，请稍后重试");
    }

    public BenefitEntitlementSummaryBO getMyEntitlements(Integer userId) {
        validateUser(userId);
        return summarize(entitlementMapper.selectByUserId(userId));
    }

    public BenefitEntitlementSummaryBO getInProject(Integer userId, int project) {
        validateUser(userId);
        return summarize(entitlementMapper.inProject(userId, project));
    }

    private BenefitEntitlementSummaryBO summarize(List<UserAiEntitlementPO> records) {
        if (records == null) {
            records = Collections.emptyList();
        }
        Date now = new Date();
        long total = 0L;
        long used = 0L;
        long remaining = 0L;
        List<BenefitEntitlementBO> items = new ArrayList<>(records.size());
        for (UserAiEntitlementPO record : records) {
            int totalQuota = safe(record.getTotalQuota());
            int usedQuota = Math.min(totalQuota, safe(record.getUsedQuota()));
            boolean expired = record.getExpireTime() != null && !record.getExpireTime().after(now);
            int itemRemaining = expired ? 0 : Math.max(0, totalQuota - usedQuota);
            int displayStatus = expired ? EXPIRED_STATUS : safe(record.getStatus());
            total += totalQuota;
            used += usedQuota;
            remaining += itemRemaining;
            items.add(new BenefitEntitlementBO(record.getId(), record.getActivityId(), totalQuota,
                    usedQuota, itemRemaining, displayStatus, record.getExpireTime()));
        }
        return new BenefitEntitlementSummaryBO(total, used, remaining, items);
    }

    private int safe(Integer value) {
        return value == null ? 0 : value;
    }

    private void validateUser(Integer userId) {
        CheckUtil.Biz.INSTANCE.isTrue(userId != null && userId > 0, "用户未登录");
    }
}
