package com.life.bank.palm.service.community.bo;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class PostViewBO {
    private final boolean counted;
    /** Null when rate limiting fails closed without reading MySQL. */
    private final Integer viewCnt;
    private final String reason;
}
