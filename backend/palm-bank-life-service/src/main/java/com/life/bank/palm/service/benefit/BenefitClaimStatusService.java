package com.life.bank.palm.service.benefit;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.common.utils.CheckUtil;
import com.life.bank.palm.dao.benefit.mapper.AiBenefitClaimMapper;
import com.life.bank.palm.dao.benefit.pojo.AiBenefitClaimPO;
import com.life.bank.palm.service.benefit.bo.BenefitClaimStatusBO;
import com.life.bank.palm.service.benefit.cache.BenefitClaimStatusCache;
import com.life.bank.palm.service.benefit.cache.BenefitClaimStatusSnapshot;
import com.life.bank.palm.service.benefit.enums.BenefitClaimStatusEnum;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

@Service
public class BenefitClaimStatusService {

    private static final String NOT_FOUND_MESSAGE = "事件不存在或状态已过期";

    private final BenefitClaimStatusCache statusCache;
    private final AiBenefitClaimMapper claimMapper;

    public BenefitClaimStatusService(BenefitClaimStatusCache statusCache,
                                     AiBenefitClaimMapper claimMapper) {
        this.statusCache = statusCache;
        this.claimMapper = claimMapper;
    }

    public BenefitClaimStatusBO getByEventId(String eventId, Integer userId) {
        validate(eventId, userId);
        BenefitClaimStatusSnapshot cached = statusCache.get(eventId);
        if (cached != null && cached.getStatus() != null) {
            ensureOwner(cached.getUserId(), userId);
            return new BenefitClaimStatusBO(cached.getEventId(), cached.getActivityId(),
                    cached.getQuotaAmount(), cached.getStatus(), cached.getFailReason());
        }
        AiBenefitClaimPO claim = claimMapper.selectByEventId(eventId);
        if (claim == null) {
            throw new CommonBizException(NOT_FOUND_MESSAGE);
        }
        ensureOwner(claim.getUserId(), userId);
        return from(claim);
    }

    public BenefitClaimStatusBO getByActivityId(Long activityId, Integer userId) {
        CheckUtil.Biz.INSTANCE
                .isTrue(activityId != null && activityId > 0, "活动 ID 不合法")
                .isTrue(userId != null && userId > 0, "用户未登录");
        String eventId = statusCache.getEventId(activityId, userId);
        if (StringUtils.isNotBlank(eventId)) {
            return getByEventId(eventId, userId);
        }
        AiBenefitClaimPO claim = claimMapper.selectByActivityAndUser(activityId, userId);
        if (claim == null) {
            // 按活动恢复页面时，尚未领取是正常空状态；按事件查询仍严格拒绝不存在/越权事件。
            return null;
        }
        return from(claim);
    }

    private BenefitClaimStatusBO from(AiBenefitClaimPO claim) {
        return new BenefitClaimStatusBO(claim.getEventId(), claim.getActivityId(),
                claim.getQuotaAmount(), toStatus(claim.getStatus()), claim.getFailReason());
    }

    private BenefitClaimStatusEnum toStatus(Integer status) {
        if (Integer.valueOf(1).equals(status)) {
            return BenefitClaimStatusEnum.SUCCESS;
        }
        if (Integer.valueOf(2).equals(status)) {
            return BenefitClaimStatusEnum.FAILED;
        }
        return BenefitClaimStatusEnum.PROCESSING;
    }

    private void validate(String eventId, Integer userId) {
        CheckUtil.Biz.INSTANCE
                .isTrue(StringUtils.isNotBlank(eventId) && eventId.length() <= 64, "事件 ID 不合法")
                .isTrue(userId != null && userId > 0, "用户未登录");
    }

    private void ensureOwner(Integer ownerUserId, Integer currentUserId) {
        if (!currentUserId.equals(ownerUserId)) {
            // 不向其他用户泄露事件是否存在。
            throw new CommonBizException(NOT_FOUND_MESSAGE);
        }
    }
}
