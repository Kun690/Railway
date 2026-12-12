package com.life.bank.palm.service.benefit.bo;

import com.life.bank.palm.service.benefit.enums.BenefitClaimStatusEnum;
import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class BenefitClaimStatusBO {

    private String eventId;
    private Long activityId;
    private Integer quotaAmount;
    private BenefitClaimStatusEnum status;
    private String failReason;
}
