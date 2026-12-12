package com.life.bank.palm.service.benefit.cache;

import com.life.bank.palm.service.benefit.enums.BenefitClaimStatusEnum;
import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class BenefitClaimStatusSnapshot {

    private String eventId;
    private Long activityId;
    private Integer userId;
    private BenefitClaimStatusEnum status;
    private Integer quotaAmount;
    private String failReason;
}
