package com.life.bank.palm.service.benefit.cache;

import com.life.bank.palm.dao.benefit.pojo.AiBenefitActivityPO;
import com.life.bank.palm.service.benefit.config.BenefitCacheProperties;
import com.life.bank.palm.service.benefit.constant.BenefitCacheKeys;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.config.Config;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 使用 -Dit.redis.address=redis://127.0.0.1:6379 显式启用，不依赖日常单元测试环境。
 */
class BenefitActivityCacheClientRedisIntegrationTest {

    private static RedissonClient redissonClient;
    private static BenefitActivityCacheClient cacheClient;

    @BeforeAll
    static void setUpRedis() {
        String redisAddress = System.getProperty("it.redis.address");
        assumeTrue(StringUtils.isNotBlank(redisAddress), "未配置独立 Redis 集成测试地址");
        Config config = new Config();
        config.useSingleServer().setAddress(redisAddress).setDatabase(15);
        redissonClient = Redisson.create(config);

        BenefitCacheProperties properties = new BenefitCacheProperties();
        properties.setActivityTtlMinutes(5);
        properties.setActivityTtlJitterMinutes(1);
        properties.setNullTtlMinutes(2);
        properties.setLockWaitMillis(50);
        properties.setLockLeaseSeconds(10);
        properties.setRebuildRetryTimes(50);
        properties.setRebuildRetryIntervalMillis(10);
        properties.setPostEndTtlHours(24);
        properties.setWarmupLookAheadMinutes(30);
        properties.validate();
        cacheClient = new BenefitActivityCacheClient(redissonClient, properties);
    }

    @AfterAll
    static void tearDownRedis() {
        if (redissonClient != null) {
            redissonClient.shutdown();
        }
    }

    @Test
    void shouldUseRealRedisForNullCacheAndEntityCache() {
        long activityId = uniqueId(1);
        long missingId = uniqueId(2);
        AtomicInteger entityLoads = new AtomicInteger();
        AtomicInteger missingLoads = new AtomicInteger();
        try {
            AiBenefitActivityPO activity = activity(activityId);
            assertEquals(activityId, cacheClient.getActivity(activityId, () -> {
                entityLoads.incrementAndGet();
                return activity;
            }).getId());
            assertEquals(activityId, cacheClient.getActivity(activityId, () -> {
                entityLoads.incrementAndGet();
                return null;
            }).getId());

            assertNull(cacheClient.getActivity(missingId, () -> {
                missingLoads.incrementAndGet();
                return null;
            }));
            assertNull(cacheClient.getActivity(missingId, () -> {
                missingLoads.incrementAndGet();
                return activity(missingId);
            }));

            assertEquals(1, entityLoads.get());
            assertEquals(1, missingLoads.get());
        } finally {
            deleteKeys(activityId);
            deleteKeys(missingId);
        }
    }

    @Test
    void shouldAllowOnlyOneRealRedisCacheRebuild() throws Exception {
        long activityId = uniqueId(3);
        AtomicInteger databaseLoads = new AtomicInteger();
        AiBenefitActivityPO activity = activity(activityId);
        ExecutorService executor = Executors.newFixedThreadPool(16);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<AiBenefitActivityPO>> futures = new ArrayList<>();
        try {
            for (int index = 0; index < 16; index++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return cacheClient.getActivity(activityId, () -> {
                        databaseLoads.incrementAndGet();
                        try {
                            Thread.sleep(100L);
                        } catch (InterruptedException interruptedException) {
                            Thread.currentThread().interrupt();
                        }
                        return activity;
                    });
                }));
            }
            start.countDown();
            for (Future<AiBenefitActivityPO> future : futures) {
                assertEquals(activityId, future.get(5, TimeUnit.SECONDS).getId());
            }
            assertEquals(1, databaseLoads.get());
        } finally {
            executor.shutdownNow();
            deleteKeys(activityId);
        }
    }

    @Test
    void shouldPreserveDeductedStockDuringRealRedisReheat() {
        long activityId = uniqueId(4);
        AiBenefitActivityPO activity = activity(activityId);
        try {
            cacheClient.preheatActivity(activity);
            redissonClient.<String>getBucket(BenefitCacheKeys.activityStock(activityId), StringCodec.INSTANCE)
                    .set("63", 1, TimeUnit.HOURS);

            cacheClient.preheatActivity(activity);

            assertEquals("63", redissonClient.<String>getBucket(
                    BenefitCacheKeys.activityStock(activityId), StringCodec.INSTANCE).get());
            assertTrue(redissonClient.getBucket(
                    BenefitCacheKeys.activityMeta(activityId), StringCodec.INSTANCE).remainTimeToLive() > 0);
        } finally {
            deleteKeys(activityId);
        }
    }

    private static long uniqueId(int suffix) {
        return Math.abs(System.nanoTime()) * 10L + suffix;
    }

    private static AiBenefitActivityPO activity(long id) {
        AiBenefitActivityPO activity = new AiBenefitActivityPO();
        activity.setId(id);
        activity.setActivityName("Redis integration activity");
        activity.setStatus(1);
        activity.setTotalStock(100);
        activity.setAvailableStock(100);
        activity.setQuotaAmount(10);
        activity.setBeginTime(new Date(System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(5)));
        activity.setEndTime(new Date(System.currentTimeMillis() + TimeUnit.HOURS.toMillis(2)));
        activity.setVersion(0);
        return activity;
    }

    private static void deleteKeys(long activityId) {
        redissonClient.getKeys().delete(
                BenefitCacheKeys.activity(activityId),
                BenefitCacheKeys.activityLock(activityId),
                BenefitCacheKeys.activityStock(activityId),
                BenefitCacheKeys.activityMeta(activityId));
    }
}
