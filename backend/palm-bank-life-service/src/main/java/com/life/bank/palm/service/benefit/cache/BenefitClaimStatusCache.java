package com.life.bank.palm.service.benefit.cache;

import com.life.bank.palm.service.benefit.config.BenefitClaimProperties;
import com.life.bank.palm.service.benefit.constant.BenefitCacheKeys;
import com.life.bank.palm.service.benefit.enums.BenefitClaimStatusEnum;
import com.life.bank.palm.service.benefit.event.BenefitClaimEvent;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.redisson.api.RMap;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
public class BenefitClaimStatusCache {

    private final RedissonClient redissonClient;
    private final BenefitClaimProperties properties;

    public BenefitClaimStatusCache(RedissonClient redissonClient,
                                   BenefitClaimProperties properties) {
        this.redissonClient = redissonClient;
        this.properties = properties;
    }

    /** Redis 缺失或短暂不可用均由上层回源数据库。 */
    public BenefitClaimStatusSnapshot get(String eventId) {
        try {
            RMap<String, String> statusMap = redissonClient.getMap(
                    BenefitCacheKeys.claimStatus(eventId), StringCodec.INSTANCE);
            Map<String, String> values = statusMap.readAllMap();
            if (values == null || values.isEmpty()) {
                return null;
            }
            return new BenefitClaimStatusSnapshot(
                    values.get("eventId"), parseLong(values.get("activityId")),
                    parseInteger(values.get("userId")), parseStatus(values.get("status")),
                    parseInteger(values.get("quotaAmount")), values.get("failReason"));
        } catch (RedisException | IllegalArgumentException exception) {
            log.warn("读取领取状态缓存失败，将回源数据库，eventId={}", eventId, exception);
            return null;
        }
    }

    public void put(BenefitClaimEvent event, BenefitClaimStatusEnum status, String failReason) {
        try {
            RMap<String, String> statusMap = redissonClient.getMap(
                    BenefitCacheKeys.claimStatus(event.getEventId()), StringCodec.INSTANCE);
            statusMap.put("eventId", event.getEventId());
            statusMap.put("activityId", String.valueOf(event.getActivityId()));
            statusMap.put("userId", String.valueOf(event.getUserId()));
            statusMap.put("quotaAmount", String.valueOf(event.getQuotaAmount()));
            statusMap.put("status", status.name());
            if (StringUtils.isNotBlank(failReason)) {
                statusMap.put("failReason", abbreviate(failReason));
            } else {
                statusMap.remove("failReason");
            }
            statusMap.expire(properties.getEventStatusTtlHours(), TimeUnit.HOURS);
        } catch (RedisException exception) {
            log.error("写入领取状态缓存失败，eventId={}，status={}",
                    event.getEventId(), status, exception);
        }
    }

    /** 活动查询先通过 Lua 同步写入的反向索引定位 eventId。 */
    public String getEventId(Long activityId, Integer userId) {
        try {
            RMap<String, String> index = redissonClient.getMap(
                    BenefitCacheKeys.claimEventIndex(activityId), StringCodec.INSTANCE);
            return index.get(String.valueOf(userId));
        } catch (RedisException exception) {
            log.warn("读取领取事件反向索引失败，将回源数据库，activityId={}，userId={}",
                    activityId, userId, exception);
            return null;
        }
    }

    private BenefitClaimStatusEnum parseStatus(String value) {
        return StringUtils.isBlank(value) ? null : BenefitClaimStatusEnum.valueOf(value);
    }

    private Long parseLong(String value) {
        return StringUtils.isBlank(value) ? null : Long.valueOf(value);
    }

    private Integer parseInteger(String value) {
        return StringUtils.isBlank(value) ? null : Integer.valueOf(value);
    }

    private String abbreviate(String value) {
        return StringUtils.abbreviate(value, 512);
    }
}
