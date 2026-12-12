package com.life.bank.palm.web.controller.benefit.vo;

import com.life.bank.palm.service.benefit.bo.BenefitEntitlementBO;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.Date;

@Data
@AllArgsConstructor
public class BenefitEntitlementItemVO {

    private Long id;
    private Long sourceActivityId;
    private Integer totalQuota;
    private Integer usedQuota;
    private Integer remainingQuota;
    private Integer status;
    private Date expireTime;

    public static BenefitEntitlementItemVO from(BenefitEntitlementBO source) {
        return new BenefitEntitlementItemVO(source.getId(), source.getActivityId(),
                source.getTotalQuota(), source.getUsedQuota(), source.getRemainingQuota(),
                source.getStatus(), source.getExpireTime());
    }
}
