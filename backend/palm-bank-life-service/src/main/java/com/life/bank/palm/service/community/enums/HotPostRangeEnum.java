package com.life.bank.palm.service.community.enums;

import com.life.bank.palm.common.exception.CommonBizException;

public enum HotPostRangeEnum {
    DAILY("daily"),
    WEEKLY("weekly");

    private final String value;

    HotPostRangeEnum(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public static HotPostRangeEnum parse(String value) {
        for (HotPostRangeEnum range : values()) {
            if (range.value.equalsIgnoreCase(value)) {
                return range;
            }
        }
        throw new CommonBizException("range 仅支持 daily 或 weekly");
    }
}
