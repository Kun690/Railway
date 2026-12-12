package com.life.bank.palm.service.benefit;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.benefit.mapper.UserAiEntitlementMapper;
import com.life.bank.palm.dao.benefit.pojo.UserAiEntitlementPO;
import com.life.bank.palm.service.benefit.config.BenefitEntitlementProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BenefitEntitlementServiceTest {

    @Mock
    private UserAiEntitlementMapper entitlementMapper;

    @Test
    void shouldRetryConditionalUpdateConflictAndConsumeExactlyOne() {
        UserAiEntitlementPO entitlement = new UserAiEntitlementPO();
        entitlement.setId(100L);
        when(entitlementMapper.selectNextConsumable(eq(7), any(Date.class)))
                .thenReturn(entitlement);
        when(entitlementMapper.consumeOne(eq(100L), any(Date.class))).thenReturn(0, 1);

        service(3).consumeOne(7);

        verify(entitlementMapper, times(2)).consumeOne(eq(100L), any(Date.class));
    }

    @Test
    void shouldRejectWhenNoQuotaExists() {
        when(entitlementMapper.selectNextConsumable(eq(8), any(Date.class))).thenReturn(null);
        assertThrows(CommonBizException.class, () -> service(3).consumeOne(8));
    }

    private BenefitEntitlementService service(int attempts) {
        BenefitEntitlementProperties properties = new BenefitEntitlementProperties();
        properties.setConsumeRetryTimes(attempts);
        properties.validate();
        return new BenefitEntitlementService(entitlementMapper, properties);
    }
}
