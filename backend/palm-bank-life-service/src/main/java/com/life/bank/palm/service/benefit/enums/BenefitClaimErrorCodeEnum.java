package com.life.bank.palm.service.benefit.enums;

import com.life.bank.palm.common.exception.ErrorCodeEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum BenefitClaimErrorCodeEnum implements ErrorCodeEnum {
    RATE_LIMITED(2101, "请求过于频繁，请稍后重试"),
    ACTIVITY_NOT_READY(2102, "活动不存在或尚未开放领取"),
    NOT_STARTED(2103, "活动尚未开始"),
    ENDED(2104, "活动已结束"),
    SOLD_OUT(2105, "活动权益已领完"),
    DUPLICATE(2106, "您已领取过该活动权益"),
    SERVICE_UNAVAILABLE(2107, "权益领取服务繁忙，请稍后重试");

    private final Integer code;
    private final String message;

    @Override
    public Integer getErrorCode() {
        return code;
    }

    @Override
    public String getErrorMsg() {
        return message;
    }
}
