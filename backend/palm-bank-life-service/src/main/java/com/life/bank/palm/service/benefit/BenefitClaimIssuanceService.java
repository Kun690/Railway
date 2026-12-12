package com.life.bank.palm.service.benefit;

import com.life.bank.palm.dao.benefit.mapper.AiBenefitActivityMapper;
import com.life.bank.palm.dao.benefit.mapper.AiBenefitClaimMapper;
import com.life.bank.palm.dao.benefit.mapper.UserAiEntitlementMapper;
import com.life.bank.palm.dao.benefit.pojo.AiBenefitClaimPO;
import com.life.bank.palm.dao.benefit.pojo.UserAiEntitlementPO;
import com.life.bank.palm.service.benefit.event.BenefitClaimEvent;
import com.life.bank.palm.service.benefit.event.BenefitEventFormatException;
import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import com.life.bank.palm.dao.rail.RailActivity;
import com.life.bank.palm.service.rail.RailTrainingAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Date;

@Service
public class BenefitClaimIssuanceService {

    private static final int CLAIM_PROCESSING = 0;
    private static final int CLAIM_SUCCESS = 1;
    private static final int CLAIM_FAILED = 2;
    private static final int ENTITLEMENT_VALID = 1;

    @Autowired(required = false)
    private RailTrainingAccess rail;
    private final AiBenefitClaimMapper claimMapper;
    private final AiBenefitActivityMapper activityMapper;
    private final UserAiEntitlementMapper entitlementMapper;

    public BenefitClaimIssuanceService(AiBenefitClaimMapper claimMapper,
                                       AiBenefitActivityMapper activityMapper,
                                       UserAiEntitlementMapper entitlementMapper) {
        this.claimMapper = claimMapper;
        this.activityMapper = activityMapper;
        this.entitlementMapper = entitlementMapper;
    }

    @Transactional(rollbackFor = Exception.class)
    public void issue(BenefitClaimEvent event) {
        Date occurredAt = validateAndParseOccurredAt(event);
        AiBenefitClaimPO existingByEvent = claimMapper.selectByEventId(event.getEventId());
        if (existingByEvent != null) {
            if (rail != null && (!event.getActivityId().equals(existingByEvent.getActivityId())
                    || !event.getUserId().equals(existingByEvent.getUserId()))) {
                throw new BenefitEventFormatException("事件与原申请归属不一致");
            }
            if (Integer.valueOf(CLAIM_SUCCESS).equals(existingByEvent.getStatus())
                    || Integer.valueOf(CLAIM_PROCESSING).equals(existingByEvent.getStatus())) {
                return;
            }
            // DLT 人工重放同一事件时允许 FAILED -> PROCESSING -> SUCCESS。
            claimMapper.updateStatusByEventId(event.getEventId(), CLAIM_PROCESSING, null);
        } else {
            AiBenefitClaimPO existingByUser = claimMapper.selectByActivityAndUser(
                    event.getActivityId(), event.getUserId());
            if (existingByUser != null) {
                if (rail != null) throw new BenefitIssuanceException("本人在此活动已有其他申请事件");
                return;
            }
            if (claimMapper.insertIgnore(buildClaim(event, occurredAt, CLAIM_PROCESSING, null)) != 1) {
                if (rail != null) throw new BenefitIssuanceException("并发事件待核对");
                return;
            }
        }

        RailActivity activity = rail == null ? null : rail.verify(event);
        if (activityMapper.decrementAvailableStock(event.getActivityId()) != 1) {
            throw new BenefitIssuanceException("数据库活动库存不足或活动不可用");
        }
        if (activity != null && "PRACTICAL".equals(activity.getKind())) {
            rail.bindPerson(event);
        } else {
            UserAiEntitlementPO entitlement = buildEntitlement(event);
            if (activity != null) entitlement.setExpireTime(activity.getExpireTime());
            if (entitlementMapper.insertIgnore(entitlement) != 1) {
                throw new BenefitIssuanceException("权益唯一约束冲突");
            }
        }
        if (claimMapper.updateStatusByEventId(event.getEventId(), CLAIM_SUCCESS, null) != 1) {
            throw new BenefitIssuanceException("领取记录状态更新失败");
        }
    }

    AiBenefitClaimPO buildClaim(BenefitClaimEvent event, Date occurredAt,
                                int status, String failReason) {
        AiBenefitClaimPO claim = new AiBenefitClaimPO();
        claim.setId(SnowflakeIdUtils.nextId());
        claim.setEventId(event.getEventId());
        claim.setActivityId(event.getActivityId());
        claim.setUserId(event.getUserId());
        claim.setQuotaAmount(event.getQuotaAmount());
        claim.setStatus(status);
        claim.setRequestId(event.getRequestId());
        claim.setOccurredAt(occurredAt);
        claim.setFailReason(failReason);
        return claim;
    }

    private UserAiEntitlementPO buildEntitlement(BenefitClaimEvent event) {
        UserAiEntitlementPO entitlement = new UserAiEntitlementPO();
        entitlement.setId(SnowflakeIdUtils.nextId());
        entitlement.setUserId(event.getUserId());
        entitlement.setActivityId(event.getActivityId());
        entitlement.setTotalQuota(event.getQuotaAmount());
        entitlement.setUsedQuota(0);
        entitlement.setStatus(ENTITLEMENT_VALID);
        entitlement.setVersion(0);
        // V1 活动未定义权益失效策略，保留为永久额度；后续可按产品策略设置。
        entitlement.setExpireTime(null);
        return entitlement;
    }

    public Date validateAndParseOccurredAt(BenefitClaimEvent event) {
        int version = rail == null ? BenefitClaimEvent.CURRENT_SCHEMA_VERSION : 2;
        if (event == null || !Integer.valueOf(version)
                .equals(event.getSchemaVersion()) || isBlank(event.getEventId())
                || event.getEventId().length() > 64 || event.getActivityId() == null
                || event.getActivityId() <= 0 || event.getUserId() == null || event.getUserId() <= 0
                || event.getQuotaAmount() == null || event.getQuotaAmount() <= 0
                || isBlank(event.getRequestId()) || event.getRequestId().length() > 64
                || isBlank(event.getOccurredAt())) {
            throw new BenefitEventFormatException("权益领取事件字段不合法");
        }
        try {
            if (rail != null) rail.validateEnvelope(event);
            return Date.from(OffsetDateTime.parse(event.getOccurredAt()).toInstant());
        } catch (DateTimeParseException exception) {
            throw new BenefitEventFormatException("权益领取事件 occurredAt 格式不合法", exception);
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    static int failedStatus() {
        return CLAIM_FAILED;
    }
}
