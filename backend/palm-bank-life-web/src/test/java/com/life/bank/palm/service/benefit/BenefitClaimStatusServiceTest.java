package com.life.bank.palm.service.benefit;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.benefit.mapper.AiBenefitClaimMapper;
import com.life.bank.palm.dao.benefit.pojo.AiBenefitClaimPO;
import com.life.bank.palm.service.benefit.bo.BenefitClaimStatusBO;
import com.life.bank.palm.service.benefit.cache.BenefitClaimStatusCache;
import com.life.bank.palm.service.benefit.cache.BenefitClaimStatusSnapshot;
import com.life.bank.palm.service.benefit.enums.BenefitClaimStatusEnum;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BenefitClaimStatusServiceTest {

    @Mock
    private BenefitClaimStatusCache statusCache;
    @Mock
    private AiBenefitClaimMapper claimMapper;

    @Test
    void shouldPreferOwnedRedisStatus() {
        when(statusCache.get("event-1")).thenReturn(new BenefitClaimStatusSnapshot(
                "event-1", 10L, 7, BenefitClaimStatusEnum.PROCESSING, 20, null));
        BenefitClaimStatusBO result = service().getByEventId("event-1", 7);
        assertEquals(BenefitClaimStatusEnum.PROCESSING, result.getStatus());
        verify(claimMapper, never()).selectByEventId("event-1");
    }

    @Test
    void shouldFallbackToDatabaseAndHideForeignEvent() {
        AiBenefitClaimPO record = new AiBenefitClaimPO();
        record.setEventId("event-2");
        record.setUserId(8);
        record.setActivityId(11L);
        record.setStatus(1);
        when(claimMapper.selectByEventId("event-2")).thenReturn(record);

        assertThrows(CommonBizException.class, () -> service().getByEventId("event-2", 9));
    }

    @Test
    void shouldResolveProcessingStatusByActivityFromRedisIndex() {
        when(statusCache.getEventId(12L, 10)).thenReturn("event-3");
        when(statusCache.get("event-3")).thenReturn(new BenefitClaimStatusSnapshot(
                "event-3", 12L, 10, BenefitClaimStatusEnum.PROCESSING, null, null));

        BenefitClaimStatusBO result = service().getByActivityId(12L, 10);

        assertEquals("event-3", result.getEventId());
        assertEquals(BenefitClaimStatusEnum.PROCESSING, result.getStatus());
        verify(claimMapper, never()).selectByActivityAndUser(12L, 10);
    }

    @Test
    void shouldReturnNormalEmptyStatusForUnclaimedActivity() {
        assertNull(service().getByActivityId(12L, 10));
        verify(claimMapper).selectByActivityAndUser(12L, 10);
    }

    @Test
    void shouldStillRejectMissingEventInsteadOfInventingSuccess() {
        assertThrows(CommonBizException.class, () -> service().getByEventId("missing-event", 10));
    }

    @Test
    void shouldRestoreFinalStatusByActivityFromDatabaseWhenRedisIsEmpty() {
        AiBenefitClaimPO claim = new AiBenefitClaimPO();
        claim.setEventId("completed-event");
        claim.setActivityId(12L);
        claim.setUserId(10);
        claim.setQuotaAmount(100);
        claim.setStatus(1);
        when(claimMapper.selectByActivityAndUser(12L, 10)).thenReturn(claim);

        BenefitClaimStatusBO result = service().getByActivityId(12L, 10);

        assertEquals("completed-event", result.getEventId());
        assertEquals(BenefitClaimStatusEnum.SUCCESS, result.getStatus());
        assertEquals(100, result.getQuotaAmount());
    }

    private BenefitClaimStatusService service() {
        return new BenefitClaimStatusService(statusCache, claimMapper);
    }
}
