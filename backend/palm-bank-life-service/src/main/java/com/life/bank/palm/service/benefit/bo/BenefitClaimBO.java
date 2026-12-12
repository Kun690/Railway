package com.life.bank.palm.service.benefit.bo;

import com.life.bank.palm.service.benefit.enums.BenefitClaimStatusEnum;
import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class BenefitClaimBO {

    private String eventId;
    private BenefitClaimStatusEnum status;
}
