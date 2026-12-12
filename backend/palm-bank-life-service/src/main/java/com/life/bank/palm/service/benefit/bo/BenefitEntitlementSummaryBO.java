package com.life.bank.palm.service.benefit.bo;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

@Data
@AllArgsConstructor
public class BenefitEntitlementSummaryBO {

    private Long totalQuota;
    private Long usedQuota;
    private Long remainingQuota;
    private List<BenefitEntitlementBO> entitlements;
}
