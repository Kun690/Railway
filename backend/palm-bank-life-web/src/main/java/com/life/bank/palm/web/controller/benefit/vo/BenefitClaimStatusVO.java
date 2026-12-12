package com.life.bank.palm.web.controller.benefit.vo;

import com.life.bank.palm.service.benefit.bo.BenefitClaimStatusBO;
import com.life.bank.palm.service.benefit.enums.BenefitClaimStatusEnum;
import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class BenefitClaimStatusVO {

    private String eventId;
    private Long activityId;
    private Integer quotaAmount;
    private BenefitClaimStatusEnum status;
    private String failReason;

    public static BenefitClaimStatusVO from(BenefitClaimStatusBO source) {
        if (source == null) {
            return null;
        }
        return new BenefitClaimStatusVO(source.getEventId(), source.getActivityId(),
                source.getQuotaAmount(), source.getStatus(), source.getFailReason());
    }
}
