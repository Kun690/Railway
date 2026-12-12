package com.life.bank.palm.web.controller.comunity.vo;

import lombok.Data;

/** Public author identity only; account and contact details must never appear in community responses. */
@Data
public class CommunityAuthorVO {
    private Integer id;
    private String nickname;
    private String logo;
}
