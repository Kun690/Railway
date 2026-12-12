package com.life.bank.palm.service.benefit;

import com.alibaba.fastjson.JSON;
import com.life.bank.palm.service.benefit.cache.BenefitClaimStatusCache;
import com.life.bank.palm.service.benefit.enums.BenefitClaimStatusEnum;
import com.life.bank.palm.service.benefit.event.BenefitClaimEvent;
import com.life.bank.palm.service.benefit.event.BenefitEventFormatException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

@Slf4j
@Component
public class BenefitClaimDltHandler {

    private final BenefitClaimFailureService failureService;
    private final BenefitClaimStatusCache statusCache;

    public BenefitClaimDltHandler(BenefitClaimFailureService failureService,
                                  BenefitClaimStatusCache statusCache) {
        this.failureService = failureService;
        this.statusCache = statusCache;
    }

    /** 仅在 DeadLetterPublishingRecoverer 已成功提交 DLT 消息后调用。 */
    public void afterPublished(ConsumerRecord<?, ?> record, Exception exception) {
        BenefitClaimEvent event;
        try {
            event = JSON.parseObject(String.valueOf(record.value()), BenefitClaimEvent.class);
        } catch (RuntimeException parseException) {
            // 非法 JSON 仍由 DLT 保存原 payload、topic、异常和 Kafka 时间戳。
            log.error("DLT 消息无法解析，originalTopic={}，offset={}",
                    record.topic(), record.offset(), parseException);
            return;
        }

        String reason = buildReason(record, exception);
        try {
            if (failureService.markFailed(event, reason)) {
                statusCache.put(event, BenefitClaimStatusEnum.FAILED, reason);
            }
            log.error("权益领取事件已进入 DLT，eventId={}，originalTopic={}，failedAt={}",
                    event.getEventId(), record.topic(), OffsetDateTime.now(), exception);
        } catch (BenefitEventFormatException formatException) {
            log.error("DLT 消息缺少合法事件字段，originalTopic={}，offset={}",
                    record.topic(), record.offset(), formatException);
        } catch (RuntimeException persistenceException) {
            // DLT 发布成功但失败状态暂未持久化时，不能静默吞掉；让容器之后重试该记录。
            log.error("DLT 消息失败状态持久化失败，eventId={}，originalTopic={}，offset={}",
                    event == null ? null : event.getEventId(), record.topic(), record.offset(),
                    persistenceException);
            throw persistenceException;
        }
    }

    private String buildReason(ConsumerRecord<?, ?> record, Exception exception) {
        Throwable root = exception;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return StringUtils.abbreviate("topic=" + record.topic()
                + ";failedAt=" + OffsetDateTime.now()
                + ";error=" + root.getClass().getSimpleName()
                + ":" + StringUtils.defaultString(root.getMessage()), 512);
    }
}
