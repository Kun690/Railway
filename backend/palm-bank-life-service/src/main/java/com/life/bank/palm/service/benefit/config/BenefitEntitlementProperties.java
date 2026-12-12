package com.life.bank.palm.service.benefit.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;

@Data
@Component
@ConfigurationProperties(prefix = "benefit.entitlement")
public class BenefitEntitlementProperties {

    private int consumeRetryTimes = 10;

    @PostConstruct
    public void validate() {
        if (consumeRetryTimes <= 0) {
            throw new IllegalStateException("benefit.entitlement.consume-retry-times 必须为正数");
        }
    }
}
