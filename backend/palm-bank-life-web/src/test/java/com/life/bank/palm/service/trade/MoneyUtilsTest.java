package com.life.bank.palm.service.trade;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.service.trade.utils.MoneyUtils;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MoneyUtilsTest {

    @Test
    void shouldNormalizeValidCurrencyAmount() {
        assertEquals(new BigDecimal("12.30"), MoneyUtils.parsePositiveAmount(" 12.3 "));
    }

    @Test
    void shouldRejectNonPositiveAndOverPrecisionAmounts() {
        assertThrows(CommonBizException.class, () -> MoneyUtils.parsePositiveAmount("0"));
        assertThrows(CommonBizException.class, () -> MoneyUtils.parsePositiveAmount("-1"));
        assertThrows(CommonBizException.class, () -> MoneyUtils.parsePositiveAmount("1.001"));
        assertThrows(CommonBizException.class, () -> MoneyUtils.parsePositiveAmount("10000000000000000"));
    }
}
