package com.life.bank.palm.service.benefit.bo;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.Date;

@Data
@AllArgsConstructor
public class BenefitEntitlementBO {

    private Long id;
    private Long activityId;
    private Integer totalQuota;
    private Integer usedQuota;
    private Integer remainingQuota;
    private Integer status;
    private Date expireTime;
}
