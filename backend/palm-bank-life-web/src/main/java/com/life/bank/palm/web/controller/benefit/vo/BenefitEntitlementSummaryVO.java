package com.life.bank.palm.web.controller.benefit.vo;

import com.life.bank.palm.service.benefit.bo.BenefitEntitlementSummaryBO;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;
import java.util.stream.Collectors;

@Data
@AllArgsConstructor
public class BenefitEntitlementSummaryVO {

    private Long totalQuota;
    private Long usedQuota;
    private Long remainingQuota;
    private List<BenefitEntitlementItemVO> entitlements;

    public static BenefitEntitlementSummaryVO from(BenefitEntitlementSummaryBO source) {
        return new BenefitEntitlementSummaryVO(source.getTotalQuota(), source.getUsedQuota(),
                source.getRemainingQuota(), source.getEntitlements().stream()
                .map(BenefitEntitlementItemVO::from).collect(Collectors.toList()));
    }
}
