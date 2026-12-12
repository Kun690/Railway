package com.life.bank.palm.service.benefit;

import com.alibaba.fastjson.JSON;
import com.life.bank.palm.service.benefit.cache.BenefitClaimStatusCache;
import com.life.bank.palm.service.benefit.enums.BenefitClaimStatusEnum;
import com.life.bank.palm.service.benefit.event.BenefitClaimEvent;
import com.life.bank.palm.service.benefit.event.BenefitEventFormatException;
import lombok.extern.slf4j.Slf4j;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class BenefitClaimEventConsumer {

    private final BenefitClaimIssuanceService issuanceService;
    private final BenefitClaimStatusCache statusCache;

    public BenefitClaimEventConsumer(BenefitClaimIssuanceService issuanceService,
                                     BenefitClaimStatusCache statusCache) {
        this.issuanceService = issuanceService;
        this.statusCache = statusCache;
    }

    @KafkaListener(topics = "${benefit.kafka.topic:ai-entitlement-claim-v1}",
            groupId = "${benefit.kafka.group-id:ai-entitlement-issuer}",
            autoStartup = "${spring.kafka.listener.auto-startup:true}",
            containerFactory = "benefitKafkaListenerContainerFactory")
    public void consume(String payload) {
        BenefitClaimEvent event = parse(payload);
        issuanceService.issue(event);
        // issue() 由事务代理执行；返回时数据库事务已提交，随后再发布最终缓存状态。
        statusCache.put(event, BenefitClaimStatusEnum.SUCCESS, null);
        log.info("活动申请已确认，eventId={}，activityId={}，userId={}，quota={}",
                event.getEventId(), event.getActivityId(), event.getUserId(), event.getQuotaAmount());
    }

    public BenefitClaimEvent parse(String payload) {
        try {
            BenefitClaimEvent event = JSON.parseObject(payload, BenefitClaimEvent.class);
            issuanceService.validateAndParseOccurredAt(event);
            return event;
        } catch (BenefitEventFormatException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new BenefitEventFormatException("权益领取事件 JSON 格式不合法", exception);
        }
    }
}
