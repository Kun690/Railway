package com.life.bank.palm.service.community.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum HotPostEventTypeEnum {

    VIEW(1),
    LIKE(2),
    COLLECT(3),
    COMMENT(4);

    private final int code;
}
