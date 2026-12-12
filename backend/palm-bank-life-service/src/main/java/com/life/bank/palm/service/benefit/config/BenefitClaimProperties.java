package com.life.bank.palm.service.benefit.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;

@Data
@Component
@ConfigurationProperties(prefix = "benefit.claim")
public class BenefitClaimProperties {

    /**
     * 单个活动每个限流周期允许进入 Lua 领取链路的请求数。
     */
    private long permitsPerInterval = 200L;

    private long rateIntervalSeconds = 1L;

    /**
     * Redisson 限流器空闲 Key 的过期时间，避免已结束活动长期占用 Redis。
     */
    private long rateLimiterTtlSeconds = 300L;

    /**
     * 领取事件在 Redis 中保留两天，P3 消费落库后更新为最终状态。
     */
    private long eventStatusTtlHours = 48L;

    @PostConstruct
    public void validate() {
        if (permitsPerInterval <= 0 || rateIntervalSeconds <= 0
                || rateLimiterTtlSeconds <= 0 || eventStatusTtlHours <= 0) {
            throw new IllegalStateException("benefit.claim 配置必须为合法正数");
        }
    }
}
