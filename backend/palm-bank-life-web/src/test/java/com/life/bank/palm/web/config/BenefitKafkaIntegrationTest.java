package com.life.bank.palm.web.config;

import com.life.bank.palm.service.benefit.BenefitClaimDltHandler;
import com.life.bank.palm.service.benefit.BenefitIssuanceException;
import com.life.bank.palm.service.benefit.config.BenefitKafkaProperties;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.MessageListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.utils.KafkaTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

class BenefitKafkaIntegrationTest {

    private static final String TOPIC = "p3-benefit-claim-it";
    private static final String DLT_TOPIC = TOPIC + ".DLT";
    private static EmbeddedKafkaBroker broker;

    @BeforeAll
    static void startKafka() {
        broker = new EmbeddedKafkaBroker(1, true, 3, TOPIC, DLT_TOPIC);
        broker.afterPropertiesSet();
    }

    @AfterAll
    static void stopKafka() {
        if (broker != null) {
            broker.destroy();
        }
    }

    @Test
    void shouldRetryTwiceThenPublishDltWithOriginalMetadata() throws Exception {
        BenefitKafkaProperties properties = new BenefitKafkaProperties();
        properties.setBootstrapServers(broker.getBrokersAsString());
        properties.setTopic(TOPIC);
        properties.setDltTopic(DLT_TOPIC);
        properties.setGroupId("p3-it-issuer-" + UUID.randomUUID());
        properties.setRetryAttempts(2L);
        properties.setRetryBackoffMillis(50L);
        properties.validate();

        BenefitKafkaConfig config = new BenefitKafkaConfig();
        ProducerFactory<String, String> producerFactory = config.benefitProducerFactory(properties);
        KafkaTemplate<String, String> template = config.kafkaTemplate(producerFactory);
        BenefitClaimDltHandler dltHandler = mock(BenefitClaimDltHandler.class);
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                config.benefitKafkaListenerContainerFactory(
                        config.benefitConsumerFactory(properties), template, properties, dltHandler);

        AtomicInteger attempts = new AtomicInteger();
        ConcurrentMessageListenerContainer<String, String> container = factory.createContainer(TOPIC);
        container.getContainerProperties().setGroupId(properties.getGroupId());
        container.setupMessageListener((MessageListener<String, String>) record -> {
            attempts.incrementAndGet();
            throw new BenefitIssuanceException("forced database failure");
        });

        Map<String, Object> verifierProps = KafkaTestUtils.consumerProps(
                "p3-dlt-verifier-" + UUID.randomUUID(), "false", broker);
        Consumer<String, String> dltConsumer = new DefaultKafkaConsumerFactory<>(
                verifierProps, new StringDeserializer(), new StringDeserializer()).createConsumer();
        broker.consumeFromAnEmbeddedTopic(dltConsumer, DLT_TOPIC);
        try {
            container.start();
            template.send(TOPIC, "20001", "{\"eventId\":\"event-it\"}")
                    .get(10, TimeUnit.SECONDS);

            ConsumerRecord<String, String> dltRecord = KafkaTestUtils.getSingleRecord(
                    dltConsumer, DLT_TOPIC, 15000L);
            assertEquals(3, attempts.get());
            assertEquals("20001", dltRecord.key());
            assertEquals("{\"eventId\":\"event-it\"}", dltRecord.value());
            Header originalTopic = dltRecord.headers().lastHeader(KafkaHeaders.DLT_ORIGINAL_TOPIC);
            assertNotNull(originalTopic);
            assertEquals(TOPIC, new String(originalTopic.value(), StandardCharsets.UTF_8));
            assertNotNull(dltRecord.headers().lastHeader(KafkaHeaders.DLT_EXCEPTION_FQCN));
            assertNotNull(dltRecord.headers().lastHeader(KafkaHeaders.DLT_ORIGINAL_TIMESTAMP));
            verify(dltHandler, timeout(5000)).afterPublished(any(), any());
        } finally {
            container.stop();
            dltConsumer.close();
            template.destroy();
            producerFactory.reset();
        }
    }

    @Test
    void shouldDrainMessagesPublishedWhileConsumerIsStopped() throws Exception {
        BenefitKafkaProperties properties = new BenefitKafkaProperties();
        properties.setBootstrapServers(broker.getBrokersAsString());
        properties.setTopic(TOPIC);
        properties.setDltTopic(DLT_TOPIC);
        properties.setGroupId("p5-backlog-it-" + UUID.randomUUID());
        properties.validate();

        BenefitKafkaConfig config = new BenefitKafkaConfig();
        ProducerFactory<String, String> producerFactory = config.benefitProducerFactory(properties);
        KafkaTemplate<String, String> template = config.kafkaTemplate(producerFactory);
        CountDownLatch drained = new CountDownLatch(20);
        ConcurrentMessageListenerContainer<String, String> container = null;
        try {
            for (int index = 0; index < 20; index++) {
                template.send(TOPIC, "p5-user-" + index, "p5-backlog-" + index)
                        .get(10, TimeUnit.SECONDS);
            }

            ConsumerFactory<String, String> consumerFactory = config.benefitConsumerFactory(properties);
            ConcurrentKafkaListenerContainerFactory<String, String> factory =
                    new ConcurrentKafkaListenerContainerFactory<>();
            factory.setConsumerFactory(consumerFactory);
            container = factory.createContainer(TOPIC);
            container.getContainerProperties().setGroupId(properties.getGroupId());
            container.setupMessageListener((MessageListener<String, String>) record -> {
                if (record.value().startsWith("p5-backlog-")) {
                    drained.countDown();
                }
            });

            container.start();
            assertEquals(true, drained.await(15, TimeUnit.SECONDS));
            assertEquals(0L, drained.getCount());
        } finally {
            if (container != null) {
                container.stop();
            }
            template.destroy();
            producerFactory.reset();
        }
    }
}
