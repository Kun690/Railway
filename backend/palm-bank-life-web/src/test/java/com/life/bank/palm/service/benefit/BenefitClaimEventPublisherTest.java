package com.life.bank.palm.service.benefit;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.service.benefit.cache.BenefitClaimRedisClient;
import com.life.bank.palm.service.benefit.config.BenefitKafkaProperties;
import com.life.bank.palm.service.benefit.event.BenefitClaimEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.util.concurrent.SettableListenableFuture;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BenefitClaimEventPublisherTest {

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;
    @Mock
    private BenefitClaimRedisClient claimRedisClient;

    @Test
    void shouldCompensateExplicitSendFailure() {
        SettableListenableFuture<SendResult<String, String>> future = new SettableListenableFuture<>();
        future.setException(new IllegalStateException("broker rejected"));
        when(kafkaTemplate.send(eq("ai-entitlement-claim-v1"), eq("7"), anyString()))
                .thenReturn(future);
        BenefitClaimEvent event = event();

        assertThrows(CommonBizException.class, () -> publisher(100).publish(event));

        verify(claimRedisClient, atLeastOnce()).compensate(
                10L, 7, "event-1", "KAFKA_SEND_FAILED");
    }

    @Test
    void shouldKeepProcessingWhenKafkaResultIsUncertain() {
        SettableListenableFuture<SendResult<String, String>> future = new SettableListenableFuture<>();
        when(kafkaTemplate.send(eq("ai-entitlement-claim-v1"), eq("7"), anyString()))
                .thenReturn(future);

        assertDoesNotThrow(() -> publisher(1).publish(event()));

        verify(claimRedisClient, never()).compensate(eq(10L), eq(7), eq("event-1"), anyString());
    }

    private BenefitClaimEventPublisher publisher(long timeoutMillis) {
        BenefitKafkaProperties properties = new BenefitKafkaProperties();
        properties.setSendConfirmTimeoutMillis(timeoutMillis);
        properties.validate();
        return new BenefitClaimEventPublisher(kafkaTemplate, properties, claimRedisClient);
    }

    private BenefitClaimEvent event() {
        return BenefitClaimEvent.now("event-1", 10L, 7, 20, "request-1");
    }
}
