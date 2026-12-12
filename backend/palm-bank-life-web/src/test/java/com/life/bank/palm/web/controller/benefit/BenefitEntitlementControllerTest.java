package com.life.bank.palm.web.controller.benefit;

import com.life.bank.palm.common.result.CommonResponse;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.benefit.BenefitClaimStatusService;
import com.life.bank.palm.service.benefit.BenefitEntitlementService;
import com.life.bank.palm.service.benefit.bo.BenefitClaimStatusBO;
import com.life.bank.palm.service.benefit.enums.BenefitClaimStatusEnum;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import com.life.bank.palm.web.controller.benefit.vo.BenefitClaimStatusVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BenefitEntitlementControllerTest {
    @Mock private BenefitClaimStatusService statusService;
    @Mock private BenefitEntitlementService entitlementService;
    private BenefitEntitlementController controller;

    @BeforeEach
    void setUp() {
        UserPO user = new UserPO();
        user.setId(7);
        RequestContextUtil.initUser(user);
        controller = new BenefitEntitlementController(statusService, entitlementService);
    }

    @AfterEach
    void tearDown() {
        RequestContextUtil.clearContext();
    }

    @Test
    void shouldReturnSuccessfulNullPayloadWhenNoClaimCanBeQueried() {
        CommonResponse<BenefitClaimStatusVO> response = controller.getClaimStatusByActivity(1L);
        assertTrue(response.isSuccess());
        assertEquals(0, response.getCode());
        assertNull(response.getData());
        verify(statusService).getByActivityId(1L, 7);
    }

    @Test
    void shouldRestoreProcessingStatusForCurrentServerSideUser() {
        when(statusService.getByActivityId(1L, 7)).thenReturn(new BenefitClaimStatusBO(
                "test-event", 1L, 100, BenefitClaimStatusEnum.PROCESSING, null));
        CommonResponse<BenefitClaimStatusVO> response = controller.getClaimStatusByActivity(1L);
        assertEquals("test-event", response.getData().getEventId());
        assertEquals(BenefitClaimStatusEnum.PROCESSING, response.getData().getStatus());
        verify(statusService).getByActivityId(1L, 7);
    }
}
