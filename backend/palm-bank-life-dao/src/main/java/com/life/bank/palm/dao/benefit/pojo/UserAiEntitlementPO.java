package com.life.bank.palm.dao.benefit.pojo;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/** 用户 AI 调用额度。 */
@Data
public class UserAiEntitlementPO implements Serializable {

    private Long id;
    private Integer userId;
    private Long activityId;
    private Integer totalQuota;
    private Integer usedQuota;
    /** 1 有效、2 已耗尽、3 已过期。 */
    private Integer status;
    private Integer version;
    private Date expireTime;
    private Date createTime;
    private Date updateTime;

    private static final long serialVersionUID = 1L;
}
