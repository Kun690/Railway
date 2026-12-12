package com.life.bank.palm.service.benefit.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;

@Data
@Component
@ConfigurationProperties(prefix = "benefit.kafka")
public class BenefitKafkaProperties {

    private String bootstrapServers = "localhost:9092";
    private String topic = "ai-entitlement-claim-v1";
    private String dltTopic = "ai-entitlement-claim-v1.DLT";
    private String groupId = "ai-entitlement-issuer";
    private int partitions = 3;
    private long retryAttempts = 2L;
    private long retryBackoffMillis = 1000L;
    private long sendConfirmTimeoutMillis = 3000L;
    private int requestTimeoutMillis = 30000;
    private int deliveryTimeoutMillis = 120000;

    @PostConstruct
    public void validate() {
        if (isBlank(bootstrapServers) || isBlank(topic) || isBlank(dltTopic) || isBlank(groupId)
                || topic.equals(dltTopic) || partitions <= 0 || retryAttempts < 0
                || retryBackoffMillis < 0 || sendConfirmTimeoutMillis <= 0
                || requestTimeoutMillis <= 0 || deliveryTimeoutMillis < requestTimeoutMillis) {
            throw new IllegalStateException("benefit.kafka 配置不合法");
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
