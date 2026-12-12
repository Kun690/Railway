package com.life.bank.palm.service.benefit.enums;

import com.life.bank.palm.common.exception.CommonBizException;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum BenefitClaimLuaResultEnum {
    SUCCESS(0L),
    ACTIVITY_NOT_READY(1L),
    NOT_STARTED(2L),
    ENDED(3L),
    SOLD_OUT(4L),
    DUPLICATE(5L);

    private final long code;

    public static BenefitClaimLuaResultEnum fromCode(Long code) {
        if (code != null) {
            for (BenefitClaimLuaResultEnum value : values()) {
                if (value.code == code) {
                    return value;
                }
            }
        }
        throw new CommonBizException("权益领取结果异常，请稍后重试");
    }
}
