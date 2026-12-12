package com.life.bank.palm.service.benefit;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.service.benefit.bo.BenefitClaimBO;
import com.life.bank.palm.service.benefit.cache.BenefitClaimRedisClient;
import com.life.bank.palm.service.benefit.enums.BenefitClaimErrorCodeEnum;
import com.life.bank.palm.service.benefit.enums.BenefitClaimLuaResultEnum;
import com.life.bank.palm.service.benefit.enums.BenefitClaimStatusEnum;
import com.life.bank.palm.service.benefit.event.BenefitClaimEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BenefitClaimServiceTest {

    @Mock
    private RateLimitService rateLimitService;
    @Mock
    private BenefitClaimRedisClient claimRedisClient;
    @Mock
    private BenefitEventIdGenerator eventIdGenerator;
    @Mock
    private BenefitActivityService activityService;
    @Mock
    private BenefitClaimEventPublisher eventPublisher;

    @Test
    void shouldReturnProcessingAfterAtomicReservation() {
        BenefitClaimService service = service();
        when(rateLimitService.tryAcquireBenefitClaim(1L)).thenReturn(true);
        when(eventIdGenerator.nextEventId()).thenReturn("event-1");
        when(activityService.getQuotaAmountForClaim(1L)).thenReturn(20);
        when(claimRedisClient.reserve(eq(1L), eq(8), eq("event-1"), anyLong()))
                .thenReturn(BenefitClaimLuaResultEnum.SUCCESS);

        BenefitClaimBO result = service.claim(1L, 8);

        assertEquals("event-1", result.getEventId());
        assertEquals(BenefitClaimStatusEnum.PROCESSING, result.getStatus());
        verify(eventPublisher).publish(any(BenefitClaimEvent.class));
    }

    @Test
    void shouldRejectRateLimitedRequestBeforeGeneratingEventOrExecutingLua() {
        BenefitClaimService service = service();
        when(rateLimitService.tryAcquireBenefitClaim(2L)).thenReturn(false);

        CommonBizException exception = assertThrows(
                CommonBizException.class, () -> service.claim(2L, 9));

        assertEquals(BenefitClaimErrorCodeEnum.RATE_LIMITED.getErrorCode(),
                exception.getErrorCode());
        verify(eventIdGenerator, never()).nextEventId();
        verify(claimRedisClient, never()).reserve(eq(2L), eq(9), eq("event-2"), anyLong());
    }

    @ParameterizedTest
    @MethodSource("businessRejections")
    void shouldMapLuaBusinessResultToSpecificError(BenefitClaimLuaResultEnum luaResult,
                                                    BenefitClaimErrorCodeEnum expectedError) {
        BenefitClaimService service = service();
        when(rateLimitService.tryAcquireBenefitClaim(3L)).thenReturn(true);
        when(eventIdGenerator.nextEventId()).thenReturn("event-3");
        when(claimRedisClient.reserve(eq(3L), eq(10), eq("event-3"), anyLong()))
                .thenReturn(luaResult);

        CommonBizException exception = assertThrows(
                CommonBizException.class, () -> service.claim(3L, 10));

        assertEquals(expectedError.getErrorCode(), exception.getErrorCode());
        assertEquals(expectedError.getErrorMsg(), exception.getErrorMsg());
    }

    @Test
    void shouldValidateIdentifiersBeforeRateLimit() {
        BenefitClaimService service = service();

        assertThrows(CommonBizException.class, () -> service.claim(0L, 1));
        assertThrows(CommonBizException.class, () -> service.claim(1L, null));

        verify(rateLimitService, never()).tryAcquireBenefitClaim(anyLong());
    }

    private BenefitClaimService service() {
        return new BenefitClaimService(rateLimitService, claimRedisClient, eventIdGenerator,
                activityService, eventPublisher);
    }

    private static Stream<Arguments> businessRejections() {
        return Stream.of(
                Arguments.of(BenefitClaimLuaResultEnum.ACTIVITY_NOT_READY,
                        BenefitClaimErrorCodeEnum.ACTIVITY_NOT_READY),
                Arguments.of(BenefitClaimLuaResultEnum.NOT_STARTED,
                        BenefitClaimErrorCodeEnum.NOT_STARTED),
                Arguments.of(BenefitClaimLuaResultEnum.ENDED,
                        BenefitClaimErrorCodeEnum.ENDED),
                Arguments.of(BenefitClaimLuaResultEnum.SOLD_OUT,
                        BenefitClaimErrorCodeEnum.SOLD_OUT),
                Arguments.of(BenefitClaimLuaResultEnum.DUPLICATE,
                        BenefitClaimErrorCodeEnum.DUPLICATE));
    }
}
