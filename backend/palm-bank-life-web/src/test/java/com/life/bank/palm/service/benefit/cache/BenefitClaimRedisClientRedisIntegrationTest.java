package com.life.bank.palm.service.benefit.cache;

import com.life.bank.palm.dao.benefit.pojo.AiBenefitActivityPO;
import com.life.bank.palm.service.benefit.RateLimitService;
import com.life.bank.palm.service.benefit.config.BenefitCacheProperties;
import com.life.bank.palm.service.benefit.config.BenefitClaimProperties;
import com.life.bank.palm.service.benefit.constant.BenefitCacheKeys;
import com.life.bank.palm.service.benefit.enums.BenefitClaimLuaResultEnum;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.redisson.Redisson;
import org.redisson.api.RMap;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.config.Config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 使用 -Dit.redis.address=redis://127.0.0.1:6379 显式启用真实 Redis P2 验证。
 */
class BenefitClaimRedisClientRedisIntegrationTest {

    private static RedissonClient redissonClient;
    private static BenefitActivityCacheClient activityCacheClient;
    private static BenefitClaimRedisClient claimRedisClient;

    @BeforeAll
    static void setUpRedis() {
        String redisAddress = System.getProperty("it.redis.address");
        assumeTrue(StringUtils.isNotBlank(redisAddress), "未配置独立 Redis 集成测试地址");
        Config config = new Config();
        config.useSingleServer()
                .setAddress(redisAddress)
                .setDatabase(14)
                .setConnectionMinimumIdleSize(16)
                .setConnectionPoolSize(64);
        redissonClient = Redisson.create(config);

        BenefitCacheProperties cacheProperties = new BenefitCacheProperties();
        cacheProperties.setActivityTtlMinutes(5L);
        cacheProperties.setActivityTtlJitterMinutes(1L);
        cacheProperties.setNullTtlMinutes(2L);
        cacheProperties.setLockWaitMillis(50L);
        cacheProperties.setLockLeaseSeconds(10L);
        cacheProperties.setRebuildRetryTimes(20);
        cacheProperties.setRebuildRetryIntervalMillis(10L);
        cacheProperties.setPostEndTtlHours(24L);
        cacheProperties.setWarmupLookAheadMinutes(30L);
        cacheProperties.validate();
        activityCacheClient = new BenefitActivityCacheClient(redissonClient, cacheProperties);

        BenefitClaimProperties claimProperties = claimProperties(2000L);
        claimRedisClient = new BenefitClaimRedisClient(redissonClient, claimProperties);
    }

    @AfterAll
    static void tearDownRedis() {
        if (redissonClient != null) {
            redissonClient.shutdown();
        }
    }

    @Test
    void shouldValidatePreheatAndActivityTimeWindow() {
        long futureActivityId = uniqueId(1);
        long missingActivityId = uniqueId(2);
        List<String> eventIds = new ArrayList<>();
        try {
            AiBenefitActivityPO futureActivity = activity(futureActivityId, 2);
            futureActivity.setBeginTime(new Date(System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(5)));
            activityCacheClient.preheatActivity(futureActivity);

            String notStartedEvent = eventId("not-started");
            eventIds.add(notStartedEvent);
            assertEquals(BenefitClaimLuaResultEnum.NOT_STARTED,
                    claimRedisClient.reserve(futureActivityId, 1, notStartedEvent,
                            System.currentTimeMillis()));
            assertEquals("2", stock(futureActivityId));
            assertFalse(keyExists(BenefitCacheKeys.claimStatus(notStartedEvent)));

            futureActivity.setBeginTime(new Date(System.currentTimeMillis() - TimeUnit.HOURS.toMillis(2)));
            futureActivity.setEndTime(new Date(System.currentTimeMillis() - TimeUnit.MINUTES.toMillis(1)));
            activityCacheClient.preheatActivity(futureActivity);
            String endedEvent = eventId("ended");
            eventIds.add(endedEvent);
            assertEquals(BenefitClaimLuaResultEnum.ENDED,
                    claimRedisClient.reserve(futureActivityId, 2, endedEvent,
                            System.currentTimeMillis()));
            assertEquals("2", stock(futureActivityId));

            String missingEvent = eventId("missing");
            eventIds.add(missingEvent);
            assertEquals(BenefitClaimLuaResultEnum.ACTIVITY_NOT_READY,
                    claimRedisClient.reserve(missingActivityId, 3, missingEvent,
                            System.currentTimeMillis()));
        } finally {
            deleteActivityKeys(futureActivityId, eventIds);
            deleteActivityKeys(missingActivityId, Collections.emptyList());
        }
    }

    @Test
    void shouldAtomicallyPreventOversellForOneThousandDistinctUsers() throws Exception {
        long activityId = uniqueId(3);
        int totalStock = 100;
        int requestCount = 1000;
        List<String> eventIds = new ArrayList<>(requestCount);
        ExecutorService executor = Executors.newFixedThreadPool(64);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<BenefitClaimLuaResultEnum>> futures = new ArrayList<>(requestCount);
        try {
            activityCacheClient.preheatActivity(activity(activityId, totalStock));
            for (int userId = 1; userId <= requestCount; userId++) {
                final int currentUserId = userId;
                final String eventId = eventId("oversell-" + userId);
                eventIds.add(eventId);
                futures.add(executor.submit(() -> {
                    start.await();
                    return claimRedisClient.reserve(activityId, currentUserId,
                            eventId, System.currentTimeMillis());
                }));
            }

            start.countDown();
            AtomicInteger successCount = new AtomicInteger();
            AtomicInteger soldOutCount = new AtomicInteger();
            for (Future<BenefitClaimLuaResultEnum> future : futures) {
                BenefitClaimLuaResultEnum result = future.get(30, TimeUnit.SECONDS);
                if (result == BenefitClaimLuaResultEnum.SUCCESS) {
                    successCount.incrementAndGet();
                } else if (result == BenefitClaimLuaResultEnum.SOLD_OUT) {
                    soldOutCount.incrementAndGet();
                }
            }

            assertEquals(totalStock, successCount.get());
            assertEquals(requestCount - totalStock, soldOutCount.get());
            assertEquals("0", stock(activityId));
            assertEquals(totalStock, claimedUserCount(activityId));
        } finally {
            executor.shutdownNow();
            deleteActivityKeys(activityId, eventIds);
        }
    }

    @Test
    void shouldAllowOnlyOneReservationForConcurrentDuplicateUser() throws Exception {
        long activityId = uniqueId(4);
        int requestCount = 100;
        int userId = 77;
        List<String> eventIds = new ArrayList<>(requestCount);
        ExecutorService executor = Executors.newFixedThreadPool(32);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<BenefitClaimLuaResultEnum>> futures = new ArrayList<>(requestCount);
        try {
            activityCacheClient.preheatActivity(activity(activityId, 100));
            for (int index = 0; index < requestCount; index++) {
                final String eventId = eventId("duplicate-" + index);
                eventIds.add(eventId);
                futures.add(executor.submit(() -> {
                    start.await();
                    return claimRedisClient.reserve(activityId, userId,
                            eventId, System.currentTimeMillis());
                }));
            }

            start.countDown();
            int successCount = 0;
            int duplicateCount = 0;
            for (Future<BenefitClaimLuaResultEnum> future : futures) {
                BenefitClaimLuaResultEnum result = future.get(20, TimeUnit.SECONDS);
                if (result == BenefitClaimLuaResultEnum.SUCCESS) {
                    successCount++;
                } else if (result == BenefitClaimLuaResultEnum.DUPLICATE) {
                    duplicateCount++;
                }
            }

            assertEquals(1, successCount);
            assertEquals(requestCount - 1, duplicateCount);
            assertEquals("99", stock(activityId));
            assertEquals(1, claimedUserCount(activityId));

            String successfulEventId = findExistingEvent(eventIds);
            RMap<String, String> status = redissonClient.getMap(
                    BenefitCacheKeys.claimStatus(successfulEventId), StringCodec.INSTANCE);
            assertEquals("PROCESSING", status.get("status"));
            assertEquals(String.valueOf(activityId), status.get("activityId"));
            assertEquals(String.valueOf(userId), status.get("userId"));
            assertTrue(status.remainTimeToLive() > 0L);
            RMap<String, String> eventIndex = redissonClient.getMap(
                    BenefitCacheKeys.claimEventIndex(activityId), StringCodec.INSTANCE);
            assertEquals(successfulEventId, eventIndex.get(String.valueOf(userId)));
        } finally {
            executor.shutdownNow();
            deleteActivityKeys(activityId, eventIds);
        }
    }

    @Test
    void shouldRateLimitAndRecoverAfterTheConfiguredWindow() throws Exception {
        long activityId = uniqueId(5);
        BenefitClaimProperties properties = claimProperties(2L);
        RateLimitService rateLimitService = new RateLimitService(redissonClient, properties);
        try {
            assertTrue(rateLimitService.tryAcquireBenefitClaim(activityId));
            assertTrue(rateLimitService.tryAcquireBenefitClaim(activityId));
            assertFalse(rateLimitService.tryAcquireBenefitClaim(activityId));

            Thread.sleep(1100L);

            assertTrue(rateLimitService.tryAcquireBenefitClaim(activityId));
        } finally {
            redissonClient.getRateLimiter(BenefitCacheKeys.claimRateLimit(activityId)).delete();
        }
    }

    @Test
    void shouldCompensateKafkaSendFailureExactlyOnce() {
        long activityId = uniqueId(6);
        int userId = 88;
        String eventId = eventId("compensate");
        try {
            activityCacheClient.preheatActivity(activity(activityId, 1));
            assertEquals(BenefitClaimLuaResultEnum.SUCCESS,
                    claimRedisClient.reserve(activityId, userId, eventId,
                            System.currentTimeMillis()));

            assertTrue(claimRedisClient.compensate(activityId, userId, eventId,
                    "KAFKA_SEND_FAILED"));
            assertEquals("1", stock(activityId));
            assertEquals(0, claimedUserCount(activityId));
            RMap<String, String> status = redissonClient.getMap(
                    BenefitCacheKeys.claimStatus(eventId), StringCodec.INSTANCE);
            assertEquals("FAILED", status.get("status"));
            assertEquals("1", status.get("compensated"));

            assertFalse(claimRedisClient.compensate(activityId, userId, eventId,
                    "KAFKA_SEND_FAILED"));
            assertEquals("1", stock(activityId));
        } finally {
            deleteActivityKeys(activityId, Collections.singletonList(eventId));
        }
    }

    private static BenefitClaimProperties claimProperties(long permits) {
        BenefitClaimProperties properties = new BenefitClaimProperties();
        properties.setPermitsPerInterval(permits);
        properties.setRateIntervalSeconds(1L);
        properties.setRateLimiterTtlSeconds(60L);
        properties.setEventStatusTtlHours(48L);
        properties.validate();
        return properties;
    }

    private static AiBenefitActivityPO activity(long id, int stock) {
        AiBenefitActivityPO activity = new AiBenefitActivityPO();
        activity.setId(id);
        activity.setActivityName("P2 Redis integration activity");
        activity.setStatus(1);
        activity.setTotalStock(stock);
        activity.setAvailableStock(stock);
        activity.setQuotaAmount(20);
        activity.setBeginTime(new Date(System.currentTimeMillis() - TimeUnit.MINUTES.toMillis(1)));
        activity.setEndTime(new Date(System.currentTimeMillis() + TimeUnit.HOURS.toMillis(2)));
        activity.setVersion(0);
        return activity;
    }

    private static long uniqueId(int suffix) {
        return Math.abs(System.nanoTime()) * 10L + suffix;
    }

    private static String eventId(String suffix) {
        return "p2it-" + System.nanoTime() + "-" + suffix;
    }

    private static String stock(long activityId) {
        return redissonClient.<String>getBucket(
                BenefitCacheKeys.activityStock(activityId), StringCodec.INSTANCE).get();
    }

    private static int claimedUserCount(long activityId) {
        return redissonClient.<String>getSet(
                BenefitCacheKeys.activityClaimed(activityId), StringCodec.INSTANCE).size();
    }

    private static boolean keyExists(String key) {
        return redissonClient.getBucket(key, StringCodec.INSTANCE).isExists();
    }

    private static String findExistingEvent(List<String> eventIds) {
        for (String eventId : eventIds) {
            if (keyExists(BenefitCacheKeys.claimStatus(eventId))) {
                return eventId;
            }
        }
        throw new AssertionError("未找到成功预扣的事件状态");
    }

    private static void deleteActivityKeys(long activityId, List<String> eventIds) {
        List<String> keys = new ArrayList<>();
        keys.add(BenefitCacheKeys.activity(activityId));
        keys.add(BenefitCacheKeys.activityLock(activityId));
        keys.add(BenefitCacheKeys.activityStock(activityId));
        keys.add(BenefitCacheKeys.activityMeta(activityId));
        keys.add(BenefitCacheKeys.activityClaimed(activityId));
        keys.add(BenefitCacheKeys.claimEventIndex(activityId));
        for (String eventId : eventIds) {
            keys.add(BenefitCacheKeys.claimStatus(eventId));
        }
        redissonClient.getKeys().delete(keys.toArray(new String[0]));
        redissonClient.getRateLimiter(BenefitCacheKeys.claimRateLimit(activityId)).delete();
    }
}
