package com.life.bank.palm.service.benefit;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.service.benefit.config.BenefitClaimProperties;
import com.life.bank.palm.service.benefit.constant.BenefitCacheKeys;
import com.life.bank.palm.service.benefit.enums.BenefitClaimErrorCodeEnum;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RRateLimiter;
import org.redisson.api.RateIntervalUnit;
import org.redisson.api.RateType;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * 仅承载活动领取入口的轻量活动级限流，不扩展为通用风控平台。
 */
@Slf4j
@Service
public class RateLimitService {

    private final RedissonClient redissonClient;
    private final BenefitClaimProperties properties;

    public RateLimitService(RedissonClient redissonClient, BenefitClaimProperties properties) {
        this.redissonClient = redissonClient;
        this.properties = properties;
    }

    public boolean tryAcquireBenefitClaim(Long activityId) {
        String rateLimitKey = BenefitCacheKeys.claimRateLimit(activityId);
        try {
            RRateLimiter rateLimiter = redissonClient.getRateLimiter(rateLimitKey);
            rateLimiter.trySetRate(RateType.OVERALL,
                    properties.getPermitsPerInterval(),
                    properties.getRateIntervalSeconds(),
                    RateIntervalUnit.SECONDS);
            boolean acquired = rateLimiter.tryAcquire();
            rateLimiter.expire(properties.getRateLimiterTtlSeconds(), TimeUnit.SECONDS);
            return acquired;
        } catch (RedisException redisException) {
            log.error("活动领取限流器不可用，activityId={}，rateLimitKey={}",
                    activityId, rateLimitKey, redisException);
            throw new CommonBizException(BenefitClaimErrorCodeEnum.SERVICE_UNAVAILABLE);
        }
    }
}
