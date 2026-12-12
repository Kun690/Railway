package com.life.bank.palm.service.benefit;

import com.life.bank.palm.dao.benefit.mapper.AiBenefitActivityMapper;
import com.life.bank.palm.dao.benefit.mapper.AiBenefitClaimMapper;
import com.life.bank.palm.dao.benefit.mapper.UserAiEntitlementMapper;
import com.life.bank.palm.dao.benefit.pojo.AiBenefitClaimPO;
import com.life.bank.palm.service.benefit.event.BenefitClaimEvent;
import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import com.life.bank.palm.service.snowflake.config.SnowflakeIdWorker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BenefitClaimIssuanceServiceTest {

    @Mock
    private AiBenefitClaimMapper claimMapper;
    @Mock
    private AiBenefitActivityMapper activityMapper;
    @Mock
    private UserAiEntitlementMapper entitlementMapper;

    @BeforeEach
    void setUpSnowflake() {
        SnowflakeIdUtils.setSnowflakeIdWorker(new SnowflakeIdWorker(1, 1));
    }

    @Test
    void shouldIssueOnlyOnceForDuplicatedEvent() {
        BenefitClaimEvent event = BenefitClaimEvent.now("event-1", 10L, 20, 30, "request-1");
        AiBenefitClaimPO successful = new AiBenefitClaimPO();
        successful.setStatus(1);
        when(claimMapper.selectByEventId("event-1")).thenReturn(null, successful);
        when(claimMapper.selectByActivityAndUser(10L, 20)).thenReturn(null);
        when(claimMapper.insertIgnore(any(AiBenefitClaimPO.class))).thenReturn(1);
        when(activityMapper.decrementAvailableStock(10L)).thenReturn(1);
        when(entitlementMapper.insertIgnore(any())).thenReturn(1);
        when(claimMapper.updateStatusByEventId("event-1", 1, null)).thenReturn(1);
        BenefitClaimIssuanceService service = service();

        for (int delivery = 0; delivery < 10; delivery++) {
            service.issue(event);
        }

        verify(activityMapper, times(1)).decrementAvailableStock(10L);
        verify(entitlementMapper, times(1)).insertIgnore(any());
        verify(claimMapper, times(1)).insertIgnore(any(AiBenefitClaimPO.class));
    }

    @Test
    void shouldStopTransactionWhenDatabaseStockCannotBeDecremented() {
        BenefitClaimEvent event = BenefitClaimEvent.now("event-2", 11L, 21, 30, "request-2");
        when(claimMapper.selectByEventId("event-2")).thenReturn(null);
        when(claimMapper.selectByActivityAndUser(11L, 21)).thenReturn(null);
        when(claimMapper.insertIgnore(any(AiBenefitClaimPO.class))).thenReturn(1);
        when(activityMapper.decrementAvailableStock(11L)).thenReturn(0);

        assertThrows(BenefitIssuanceException.class, () -> service().issue(event));

        verify(entitlementMapper, never()).insertIgnore(any());
        verify(claimMapper, never()).updateStatusByEventId(eq("event-2"), eq(1), any());
    }

    private BenefitClaimIssuanceService service() {
        return new BenefitClaimIssuanceService(claimMapper, activityMapper, entitlementMapper);
    }
}
