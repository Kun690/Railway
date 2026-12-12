package com.life.bank.palm.service.benefit;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.service.benefit.config.BenefitClaimProperties;
import com.life.bank.palm.service.benefit.constant.BenefitCacheKeys;
import com.life.bank.palm.service.benefit.enums.BenefitClaimErrorCodeEnum;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RRateLimiter;
import org.redisson.api.RateIntervalUnit;
import org.redisson.api.RateType;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimitServiceTest {

    @Mock
    private RedissonClient redissonClient;
    @Mock
    private RRateLimiter rateLimiter;

    private BenefitClaimProperties properties;
    private RateLimitService rateLimitService;

    @BeforeEach
    void setUp() {
        properties = new BenefitClaimProperties();
        properties.setPermitsPerInterval(20L);
        properties.setRateIntervalSeconds(1L);
        properties.setRateLimiterTtlSeconds(60L);
        properties.setEventStatusTtlHours(48L);
        properties.validate();
        rateLimitService = new RateLimitService(redissonClient, properties);
    }

    @Test
    void shouldConfigureAndAcquireActivityRateLimiter() {
        when(redissonClient.getRateLimiter(BenefitCacheKeys.claimRateLimit(1L)))
                .thenReturn(rateLimiter);
        when(rateLimiter.tryAcquire()).thenReturn(true);

        assertTrue(rateLimitService.tryAcquireBenefitClaim(1L));

        verify(rateLimiter).trySetRate(
                RateType.OVERALL, 20L, 1L, RateIntervalUnit.SECONDS);
        verify(rateLimiter).expire(60L, TimeUnit.SECONDS);
    }

    @Test
    void shouldReturnFalseWhenThresholdIsExceeded() {
        when(redissonClient.getRateLimiter(BenefitCacheKeys.claimRateLimit(2L)))
                .thenReturn(rateLimiter);
        when(rateLimiter.tryAcquire()).thenReturn(false);

        assertFalse(rateLimitService.tryAcquireBenefitClaim(2L));
    }

    @Test
    void shouldFailFastWhenRedisIsUnavailable() {
        when(redissonClient.getRateLimiter(BenefitCacheKeys.claimRateLimit(3L)))
                .thenThrow(new RedisException("redis down"));

        CommonBizException exception = assertThrows(CommonBizException.class,
                () -> rateLimitService.tryAcquireBenefitClaim(3L));

        assertEquals(BenefitClaimErrorCodeEnum.SERVICE_UNAVAILABLE.getErrorCode(),
                exception.getErrorCode());
    }
}
