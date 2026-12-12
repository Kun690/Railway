package com.life.bank.palm.service.benefit;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.common.utils.CheckUtil;
import com.life.bank.palm.service.benefit.bo.BenefitClaimBO;
import com.life.bank.palm.service.benefit.cache.BenefitClaimRedisClient;
import com.life.bank.palm.service.benefit.enums.BenefitClaimErrorCodeEnum;
import com.life.bank.palm.service.benefit.enums.BenefitClaimLuaResultEnum;
import com.life.bank.palm.service.benefit.enums.BenefitClaimStatusEnum;
import com.life.bank.palm.service.benefit.event.BenefitClaimEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * P2 负责入口限流和 Redis 原子预扣；P3 在预扣成功后接入 Kafka 可靠投递。
 */
@Slf4j
@Service
public class BenefitClaimService {

    private final RateLimitService rateLimitService;
    private final BenefitClaimRedisClient claimRedisClient;
    private final BenefitEventIdGenerator eventIdGenerator;
    private final BenefitActivityService activityService;
    private final BenefitClaimEventPublisher eventPublisher;

    public BenefitClaimService(RateLimitService rateLimitService,
                               BenefitClaimRedisClient claimRedisClient,
                               BenefitEventIdGenerator eventIdGenerator,
                               BenefitActivityService activityService,
                               BenefitClaimEventPublisher eventPublisher) {
        this.rateLimitService = rateLimitService;
        this.claimRedisClient = claimRedisClient;
        this.eventIdGenerator = eventIdGenerator;
        this.activityService = activityService;
        this.eventPublisher = eventPublisher;
    }

    public BenefitClaimBO claim(Long activityId, Integer userId) {
        return claim(activityId, userId, event -> {});
    }

    public BenefitClaimBO claim(Long activityId, Integer userId,
                                java.util.function.Consumer<BenefitClaimEvent> context) {
        validateRequest(activityId, userId);
        if (!rateLimitService.tryAcquireBenefitClaim(activityId)) {
            log.warn("活动领取请求被限流，activityId={}，userId={}", activityId, userId);
            throw new CommonBizException(BenefitClaimErrorCodeEnum.RATE_LIMITED);
        }

        Integer quotaAmount = activityService.getQuotaAmountForClaim(activityId);
        String eventId = eventIdGenerator.nextEventId();
        BenefitClaimEvent event = BenefitClaimEvent.now(eventId, activityId, userId,
                quotaAmount, UUID.randomUUID().toString().replace("-", ""));
        context.accept(event);
        long requestedAt = java.time.OffsetDateTime.parse(event.getOccurredAt()).toInstant().toEpochMilli();
        BenefitClaimLuaResultEnum result = Integer.valueOf(2).equals(event.getSchemaVersion())
                ? claimRedisClient.reserve(event, requestedAt)
                : claimRedisClient.reserve(activityId, userId, eventId, requestedAt);
        ensureReservationSucceeded(result);
        eventPublisher.publish(event);
        return new BenefitClaimBO(eventId, BenefitClaimStatusEnum.PROCESSING);
    }

    private void validateRequest(Long activityId, Integer userId) {
        CheckUtil.Biz.INSTANCE
                .isTrue(activityId != null && activityId > 0, "活动 ID 不合法")
                .isTrue(userId != null && userId > 0, "用户未登录");
    }

    private void ensureReservationSucceeded(BenefitClaimLuaResultEnum result) {
        switch (result) {
            case SUCCESS:
                return;
            case ACTIVITY_NOT_READY:
                throw new CommonBizException(BenefitClaimErrorCodeEnum.ACTIVITY_NOT_READY);
            case NOT_STARTED:
                throw new CommonBizException(BenefitClaimErrorCodeEnum.NOT_STARTED);
            case ENDED:
                throw new CommonBizException(BenefitClaimErrorCodeEnum.ENDED);
            case SOLD_OUT:
                throw new CommonBizException(BenefitClaimErrorCodeEnum.SOLD_OUT);
            case DUPLICATE:
                throw new CommonBizException(BenefitClaimErrorCodeEnum.DUPLICATE);
            default:
                throw new CommonBizException(BenefitClaimErrorCodeEnum.SERVICE_UNAVAILABLE);
        }
    }
}
