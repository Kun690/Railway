package com.life.bank.palm.service.community.bo;

import lombok.Data;

/** Explicit public allow-list. Never return UserPO from social APIs. */
@Data
public class SocialUserBO {
    private Integer id;
    private String nickname;
    private String logo;
    private boolean following;
}
