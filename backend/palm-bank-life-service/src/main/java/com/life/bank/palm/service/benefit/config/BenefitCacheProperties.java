package com.life.bank.palm.service.benefit.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;

@Data
@Component
@ConfigurationProperties(prefix = "benefit.cache")
public class BenefitCacheProperties {

    private long activityTtlMinutes = 30L;
    private long activityTtlJitterMinutes = 10L;
    private long nullTtlMinutes = 3L;
    private long lockWaitMillis = 50L;
    private long lockLeaseSeconds = 10L;
    private int rebuildRetryTimes = 10;
    private long rebuildRetryIntervalMillis = 50L;
    private long postEndTtlHours = 24L;
    private long warmupLookAheadMinutes = 30L;

    @PostConstruct
    public void validate() {
        if (activityTtlMinutes <= 0 || activityTtlJitterMinutes < 0 || nullTtlMinutes <= 0
                || lockWaitMillis < 0 || lockLeaseSeconds <= 0 || rebuildRetryTimes <= 0
                || rebuildRetryIntervalMillis <= 0 || postEndTtlHours <= 0
                || warmupLookAheadMinutes < 0) {
            throw new IllegalStateException("benefit.cache 配置必须为合法正数");
        }
    }
}
