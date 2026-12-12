package com.life.bank.palm.service.benefit;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.common.utils.CheckUtil;
import com.life.bank.palm.dao.benefit.mapper.AiBenefitActivityMapper;
import com.life.bank.palm.dao.benefit.pojo.AiBenefitActivityPO;
import com.life.bank.palm.service.benefit.bo.BenefitActivityBO;
import com.life.bank.palm.service.benefit.cache.BenefitActivityCacheClient;
import com.life.bank.palm.service.benefit.config.BenefitCacheProperties;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class BenefitActivityService {

    private static final int ENABLED_STATUS = 1;

    @Value("${benefit.cache.warmup-enabled:true}")
    private boolean warmupEnabled = true;

    private final AiBenefitActivityMapper activityMapper;
    private final BenefitActivityCacheClient cacheClient;
    private final BenefitCacheProperties cacheProperties;

    public BenefitActivityService(AiBenefitActivityMapper activityMapper,
                                  BenefitActivityCacheClient cacheClient,
                                  BenefitCacheProperties cacheProperties) {
        this.activityMapper = activityMapper;
        this.cacheClient = cacheClient;
        this.cacheProperties = cacheProperties;
    }

    public BenefitActivityBO getActivityDetail(Long activityId) {
        validateActivityId(activityId);
        AiBenefitActivityPO activity = cacheClient.getActivity(
                activityId, () -> activityMapper.selectById(activityId));
        if (activity == null) {
            throw new CommonBizException("活动不存在");
        }
        Integer displayStock = cacheClient.getDisplayStock(activity);
        return BenefitActivityBO.from(activity, displayStock, new Date());
    }

    /** 领取事件只读取活动配置，不读取展示库存；通常命中 P1 详情缓存。 */
    public Integer getQuotaAmountForClaim(Long activityId) {
        validateActivityId(activityId);
        AiBenefitActivityPO activity = cacheClient.getActivity(
                activityId, () -> activityMapper.selectById(activityId));
        if (activity == null || activity.getQuotaAmount() == null || activity.getQuotaAmount() <= 0) {
            throw new CommonBizException("活动不存在或配额配置不合法");
        }
        return activity.getQuotaAmount();
    }

    public void preheatActivity(Long activityId) {
        validateActivityId(activityId);
        AiBenefitActivityPO activity = activityMapper.selectById(activityId);
        CheckUtil.Biz.INSTANCE.noNull(activity, "活动不存在");
        cacheClient.preheatActivity(activity);
    }

    /**
     * Cache Aside：事务成功后删除详情和元信息缓存；回滚时不删除。
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateActivity(AiBenefitActivityPO activity) {
        validateActivityForUpdate(activity);
        CheckUtil.Biz.INSTANCE.isTrue(activityMapper.updateByIdAndVersion(activity) == 1,
                "活动已被修改，请刷新后重试");
        evictAfterCommit(activity.getId());
    }

    @Scheduled(
            initialDelayString = "${benefit.cache.warmup-initial-delay-millis:10000}",
            fixedDelayString = "${benefit.cache.warmup-fixed-delay-millis:60000}")
    public void warmupUpcomingActivities() {
        if (!warmupEnabled) return;
        Date now = new Date();
        Date deadline = new Date(now.getTime()
                + TimeUnit.MINUTES.toMillis(cacheProperties.getWarmupLookAheadMinutes()));
        List<AiBenefitActivityPO> candidates = activityMapper.selectWarmupCandidates(
                ENABLED_STATUS, now, deadline);
        if (candidates == null) {
            candidates = Collections.emptyList();
        }
        int successCount = 0;
        for (AiBenefitActivityPO activity : candidates) {
            try {
                cacheClient.preheatActivity(activity);
                successCount++;
            } catch (RuntimeException exception) {
                log.error("活动定时预热失败，activityId={}", activity.getId(), exception);
            }
        }
        if (!candidates.isEmpty()) {
            log.info("活动定时预热结束，candidateCount={}，successCount={}",
                    candidates.size(), successCount);
        }
    }

    private void evictAfterCommit(Long activityId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            cacheClient.evictActivity(activityId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                cacheClient.evictActivity(activityId);
            }
        });
    }

    private void validateActivityId(Long activityId) {
        CheckUtil.Biz.INSTANCE.isTrue(activityId != null && activityId > 0, "活动 ID 不合法");
    }

    private void validateActivityForUpdate(AiBenefitActivityPO activity) {
        CheckUtil.Biz.INSTANCE
                .noNull(activity, "活动不能为空")
                .isTrue(activity.getId() != null && activity.getId() > 0, "活动 ID 不合法")
                .strNotBlank(activity.getActivityName(), "活动名称不能为空")
                .isTrue(StringUtils.length(activity.getActivityName()) <= 128, "活动名称不能超过128个字符")
                .isTrue(activity.getStatus() != null && activity.getStatus() >= 0
                        && activity.getStatus() <= 2, "活动状态不合法")
                .isTrue(activity.getTotalStock() != null && activity.getTotalStock() >= 0,
                        "活动总库存不合法")
                .isTrue(activity.getAvailableStock() != null && activity.getAvailableStock() >= 0
                        && activity.getAvailableStock() <= activity.getTotalStock(), "活动可用库存不合法")
                .isTrue(activity.getQuotaAmount() != null && activity.getQuotaAmount() >= 0,
                        "活动配额不合法")
                .noNull(activity.getBeginTime(), "活动开始时间不能为空")
                .noNull(activity.getEndTime(), "活动结束时间不能为空")
                .isTrue(activity.getEndTime().after(activity.getBeginTime()), "活动结束时间必须晚于开始时间")
                .isTrue(activity.getVersion() != null && activity.getVersion() >= 0, "活动版本不合法");
    }
}
