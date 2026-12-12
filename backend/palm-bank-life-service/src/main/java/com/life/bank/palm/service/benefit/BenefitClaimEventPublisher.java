package com.life.bank.palm.service.benefit;

import com.alibaba.fastjson.JSON;
import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.service.benefit.cache.BenefitClaimRedisClient;
import com.life.bank.palm.service.benefit.config.BenefitKafkaProperties;
import com.life.bank.palm.service.benefit.enums.BenefitClaimErrorCodeEnum;
import com.life.bank.palm.service.benefit.event.BenefitClaimEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;
import org.springframework.util.concurrent.ListenableFuture;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Slf4j
@Component
public class BenefitClaimEventPublisher {

    private static final String SEND_FAILURE_REASON = "KAFKA_SEND_FAILED";

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final BenefitKafkaProperties properties;
    private final BenefitClaimRedisClient claimRedisClient;

    public BenefitClaimEventPublisher(KafkaTemplate<String, String> kafkaTemplate,
                                      BenefitKafkaProperties properties,
                                      BenefitClaimRedisClient claimRedisClient) {
        this.kafkaTemplate = kafkaTemplate;
        this.properties = properties;
        this.claimRedisClient = claimRedisClient;
    }

    public void publish(BenefitClaimEvent event) {
        ListenableFuture<SendResult<String, String>> future;
        try {
            future = kafkaTemplate.send(properties.getTopic(), String.valueOf(event.getUserId()),
                    JSON.toJSONString(event));
        } catch (RuntimeException sendException) {
            compensate(event, sendException);
            throw new CommonBizException(BenefitClaimErrorCodeEnum.SERVICE_UNAVAILABLE);
        }

        future.addCallback(
                result -> log.info("权益领取事件发送成功，eventId={}，topic={}，partition={}，offset={}",
                        event.getEventId(), result.getRecordMetadata().topic(),
                        result.getRecordMetadata().partition(), result.getRecordMetadata().offset()),
                exception -> compensate(event, exception));
        try {
            future.get(properties.getSendConfirmTimeoutMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeoutException) {
            // 结果不确定时禁止回滚，回调将在最终明确失败时执行幂等补偿。
            log.warn("权益领取事件发送结果暂不确定，保留 PROCESSING，eventId={}",
                    event.getEventId(), timeoutException);
        } catch (InterruptedException interruptedException) {
            Thread.currentThread().interrupt();
            log.warn("等待 Kafka 确认时线程被中断，保留 PROCESSING，eventId={}",
                    event.getEventId(), interruptedException);
        } catch (ExecutionException executionException) {
            compensate(event, executionException.getCause());
            throw new CommonBizException(BenefitClaimErrorCodeEnum.SERVICE_UNAVAILABLE);
        }
    }

    private void compensate(BenefitClaimEvent event, Throwable throwable) {
        log.error("权益领取事件发送明确失败，开始幂等补偿，eventId={}", event.getEventId(), throwable);
        claimRedisClient.compensate(event.getActivityId(), event.getUserId(),
                event.getEventId(), SEND_FAILURE_REASON);
    }
}
