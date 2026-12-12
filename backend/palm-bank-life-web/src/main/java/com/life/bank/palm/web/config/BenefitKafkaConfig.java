package com.life.bank.palm.web.config;

import com.life.bank.palm.service.benefit.BenefitClaimDltHandler;
import com.life.bank.palm.service.benefit.config.BenefitKafkaProperties;
import com.life.bank.palm.service.benefit.event.BenefitEventFormatException;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.context.annotation.Bean;

import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

@EnableKafka
@Configuration
public class BenefitKafkaConfig {

    @Bean
    public ProducerFactory<String, String> benefitProducerFactory(BenefitKafkaProperties properties) {
        Map<String, Object> config = new HashMap<>();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, properties.getBootstrapServers());
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        config.put(ProducerConfig.RETRIES_CONFIG, Integer.MAX_VALUE);
        config.put(ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION, 5);
        config.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, properties.getRequestTimeoutMillis());
        config.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, properties.getDeliveryTimeoutMillis());
        return new DefaultKafkaProducerFactory<>(config);
    }

    @Bean
    public KafkaTemplate<String, String> kafkaTemplate(
            ProducerFactory<String, String> benefitProducerFactory) {
        return new KafkaTemplate<>(benefitProducerFactory);
    }

    @Bean
    public DefaultKafkaConsumerFactory<String, String> benefitConsumerFactory(
            BenefitKafkaProperties properties) {
        Map<String, Object> config = new HashMap<>();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, properties.getBootstrapServers());
        config.put(ConsumerConfig.GROUP_ID_CONFIG, properties.getGroupId());
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        return new DefaultKafkaConsumerFactory<>(config);
    }

    @Bean(name = "benefitKafkaListenerContainerFactory")
    public ConcurrentKafkaListenerContainerFactory<String, String> benefitKafkaListenerContainerFactory(
            DefaultKafkaConsumerFactory<String, String> benefitConsumerFactory,
            KafkaTemplate<String, String> kafkaTemplate,
            BenefitKafkaProperties properties,
            BenefitClaimDltHandler dltHandler) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(benefitConsumerFactory);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);

        DeadLetterPublishingRecoverer deadLetterRecoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, exception) -> new TopicPartition(properties.getDltTopic(), record.partition()));
        deadLetterRecoverer.setFailIfSendResultIsError(true);
        deadLetterRecoverer.setWaitForSendResultTimeout(
                Duration.ofMillis(properties.getSendConfirmTimeoutMillis()));
        ConsumerRecordRecoverer recoverer = (record, exception) -> {
            deadLetterRecoverer.accept(record, exception);
            dltHandler.afterPublished(record, exception);
        };
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(recoverer,
                new FixedBackOff(properties.getRetryBackoffMillis(), properties.getRetryAttempts()));
        errorHandler.addNotRetryableExceptions(BenefitEventFormatException.class);
        factory.setCommonErrorHandler(errorHandler);
        return factory;
    }

    @Bean
    public NewTopic benefitClaimTopic(BenefitKafkaProperties properties) {
        return TopicBuilder.name(properties.getTopic())
                .partitions(properties.getPartitions())
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic benefitClaimDltTopic(BenefitKafkaProperties properties) {
        return TopicBuilder.name(properties.getDltTopic())
                .partitions(properties.getPartitions())
                .replicas(1)
                .build();
    }
}
