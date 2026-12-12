package com.life.bank.palm.service.benefit.cache;

import com.alibaba.fastjson.JSON;
import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.service.benefit.event.BenefitClaimEvent;
import com.life.bank.palm.service.benefit.config.BenefitClaimProperties;
import com.life.bank.palm.service.benefit.constant.BenefitCacheKeys;
import com.life.bank.palm.service.benefit.enums.BenefitClaimErrorCodeEnum;
import com.life.bank.palm.service.benefit.enums.BenefitClaimLuaResultEnum;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 权益资格预扣的唯一 Redis 入口。Redis 不可用时必须快速失败，禁止绕过 Lua。
 */
@Slf4j
@Component
public class BenefitClaimRedisClient {

    private static final String CLAIM_SCRIPT_PATH = "lua/benefit_claim_reserve.lua";
    private static final String COMPENSATE_SCRIPT_PATH = "lua/benefit_claim_compensate.lua";

    private final RedissonClient redissonClient;
    private final BenefitClaimProperties properties;
    private final String claimScript;
    private final String compensateScript;

    @Autowired
    public BenefitClaimRedisClient(RedissonClient redissonClient,
                                   BenefitClaimProperties properties) {
        this(redissonClient, properties, loadScript(CLAIM_SCRIPT_PATH),
                loadScript(COMPENSATE_SCRIPT_PATH));
    }

    BenefitClaimRedisClient(RedissonClient redissonClient,
                            BenefitClaimProperties properties,
                            String claimScript) {
        this(redissonClient, properties, claimScript, "");
    }

    BenefitClaimRedisClient(RedissonClient redissonClient,
                            BenefitClaimProperties properties,
                            String claimScript,
                            String compensateScript) {
        this.redissonClient = redissonClient;
        this.properties = properties;
        this.claimScript = claimScript;
        this.compensateScript = compensateScript;
    }

    public BenefitClaimLuaResultEnum reserve(Long activityId,
                                              Integer userId,
                                              String eventId,
                                              long nowMillis) {
        return reserve(activityId, userId, eventId, nowMillis, "");
    }

    public BenefitClaimLuaResultEnum reserve(BenefitClaimEvent event, long nowMillis) {
        return reserve(event.getActivityId(), event.getUserId(), event.getEventId(), nowMillis, JSON.toJSONString(event));
    }

    private BenefitClaimLuaResultEnum reserve(Long activityId, Integer userId, String eventId,
                                               long nowMillis, String envelope) {
        List<Object> keys = Arrays.<Object>asList(
                BenefitCacheKeys.activityStock(activityId),
                BenefitCacheKeys.activityClaimed(activityId),
                BenefitCacheKeys.activityMeta(activityId),
                BenefitCacheKeys.claimStatus(eventId),
                BenefitCacheKeys.claimEventIndex(activityId));
        long eventStatusTtlSeconds = TimeUnit.HOURS.toSeconds(
                properties.getEventStatusTtlHours());
        try {
            Long resultCode = redissonClient.getScript(StringCodec.INSTANCE).eval(
                    RScript.Mode.READ_WRITE,
                    claimScript,
                    RScript.ReturnType.INTEGER,
                    keys,
                    String.valueOf(userId),
                    String.valueOf(nowMillis),
                    eventId,
                    String.valueOf(activityId),
                    String.valueOf(eventStatusTtlSeconds), envelope);
            BenefitClaimLuaResultEnum result = BenefitClaimLuaResultEnum.fromCode(resultCode);
            if (result == BenefitClaimLuaResultEnum.SUCCESS) {
                log.info("权益领取 Redis 预扣成功，eventId={}，activityId={}，userId={}",
                        eventId, activityId, userId);
            } else {
                log.debug("权益领取 Lua 业务拒绝，eventId={}，activityId={}，userId={}，resultCode={}",
                        eventId, activityId, userId, result.getCode());
            }
            return result;
        } catch (RedisException redisException) {
            log.error("权益领取 Lua 执行失败，eventId={}，activityId={}，userId={}",
                    eventId, activityId, userId, redisException);
            throw new CommonBizException(BenefitClaimErrorCodeEnum.SERVICE_UNAVAILABLE);
        }
    }

    /** 仅用于生产者明确发送失败；脚本校验事件归属并保证重复补偿不会重复回库存。 */
    public boolean compensate(Long activityId, Integer userId, String eventId, String failReason) {
        List<Object> keys = Arrays.<Object>asList(
                BenefitCacheKeys.activityStock(activityId),
                BenefitCacheKeys.activityClaimed(activityId),
                BenefitCacheKeys.claimStatus(eventId));
        try {
            Long result = redissonClient.getScript(StringCodec.INSTANCE).eval(
                    RScript.Mode.READ_WRITE, compensateScript, RScript.ReturnType.INTEGER, keys,
                    eventId, String.valueOf(activityId), String.valueOf(userId), failReason);
            boolean compensated = Long.valueOf(0L).equals(result);
            log.warn("权益领取 Kafka 发送失败补偿结束，eventId={}，activityId={}，userId={}，result={}",
                    eventId, activityId, userId, result);
            return compensated;
        } catch (RedisException redisException) {
            log.error("权益领取补偿失败，需要人工核对，eventId={}，activityId={}，userId={}",
                    eventId, activityId, userId, redisException);
            return false;
        }
    }

    public boolean holdsReservation(Long activityId, Integer userId, String eventId) {
        String script = "if redis.call('HGET',KEYS[1],ARGV[1]) == ARGV[2] then "
                + "return redis.call('SISMEMBER',KEYS[2],ARGV[1]) end return 0";
        Long held = redissonClient.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_ONLY, script,
                RScript.ReturnType.INTEGER, Arrays.asList(BenefitCacheKeys.claimEventIndex(activityId),
                BenefitCacheKeys.activityClaimed(activityId)), String.valueOf(userId), eventId);
        return Long.valueOf(1L).equals(held);
    }

    private static String loadScript(String path) {
        ClassPathResource resource = new ClassPathResource(path);
        try {
            return StreamUtils.copyToString(resource.getInputStream(), StandardCharsets.UTF_8);
        } catch (IOException ioException) {
            throw new IllegalStateException("无法加载 Lua 脚本: " + path, ioException);
        }
    }
}
