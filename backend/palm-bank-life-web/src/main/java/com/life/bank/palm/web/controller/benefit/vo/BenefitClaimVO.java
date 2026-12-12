package com.life.bank.palm.web.controller.benefit.vo;

import com.life.bank.palm.service.benefit.bo.BenefitClaimBO;
import com.life.bank.palm.service.benefit.enums.BenefitClaimStatusEnum;
import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class BenefitClaimVO {

    private String eventId;
    private BenefitClaimStatusEnum status;

    public static BenefitClaimVO from(BenefitClaimBO claim) {
        return new BenefitClaimVO(claim.getEventId(), claim.getStatus());
    }
}
