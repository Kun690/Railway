package com.life.bank.palm.service.trade.utils;

import com.life.bank.palm.common.exception.CommonBizException;
import org.apache.commons.lang3.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 资金金额解析入口，避免使用 double/float 参与账户计算。
 */
public final class MoneyUtils {

    private static final int MAX_PRECISION = 18;
    private static final int CURRENCY_SCALE = 2;

    private MoneyUtils() {
    }

    public static BigDecimal parsePositiveAmount(String amount) {
        if (StringUtils.isBlank(amount)) {
            throw new CommonBizException("金额不能为空");
        }
        final BigDecimal parsed;
        try {
            parsed = new BigDecimal(amount.trim());
        } catch (NumberFormatException ex) {
            throw new CommonBizException("金额格式不正确");
        }
        if (parsed.compareTo(BigDecimal.ZERO) <= 0) {
            throw new CommonBizException("金额必须大于0");
        }
        int integerDigits = parsed.precision() - Math.max(parsed.scale(), 0);
        if (parsed.scale() > CURRENCY_SCALE
                || parsed.precision() > MAX_PRECISION
                || integerDigits > MAX_PRECISION - CURRENCY_SCALE) {
            throw new CommonBizException("金额最多两位小数，且总长度不能超过18位");
        }
        return parsed.setScale(CURRENCY_SCALE, RoundingMode.UNNECESSARY);
    }
}
