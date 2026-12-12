package com.life.bank.palm.service.trade;

import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import com.life.bank.palm.service.snowflake.config.SnowflakeIdWorker;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.junit.jupiter.api.*;
import org.redisson.Redisson;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Explicitly enabled, uses DB 15 and deletes only its own randomly selected test user's key. */
class TradeTokenRedisIntegrationTest {
    private static RedissonClient redis;
    private TradeServiceReconciliationService service;
    private int userId;
    private RBucket<Long> bucket;

    @BeforeAll
    static void connect() {
        String address = System.getProperty("it.redis.address");
        assumeTrue(address != null && !address.trim().isEmpty(), "requires explicit test Redis address");
        Config config = new Config();
        config.setThreads(2).setNettyThreads(2);
        config.useSingleServer().setAddress(address).setDatabase(15)
                .setConnectionMinimumIdleSize(1).setConnectionPoolSize(4);
        redis = Redisson.create(config);
        SnowflakeIdUtils.setSnowflakeIdWorker(new SnowflakeIdWorker(1, 1));
    }

    @BeforeEach
    void setUp() {
        do {
            userId = ThreadLocalRandom.current().nextInt(1_000_000_000, 2_000_000_000);
            bucket = redis.getBucket("trade:token:" + userId);
        } while (bucket.isExists());
        service = new TradeServiceReconciliationService();
        ReflectionTestUtils.setField(service, "redissonClient", redis);
        initUser();
    }

    @AfterEach
    void cleanUp() {
        if (bucket != null) bucket.delete();
        RequestContextUtil.clearContext();
    }

    @AfterAll
    static void close() { if (redis != null) redis.shutdown(); }

    @Test
    @Timeout(30)
    void concurrentRequestsShareOneTokenWithOriginalTtl() throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(32);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Long>> futures = new ArrayList<>();
            for (int i = 0; i < 32; i++) futures.add(workers.submit(() -> {
                initUser();
                try { assertTrue(start.await(5, TimeUnit.SECONDS)); return service.getTradeCode(); }
                finally { RequestContextUtil.clearContext(); }
            }));
            start.countDown();
            Set<Long> tokens = new HashSet<>();
            for (Future<Long> future : futures) tokens.add(future.get(20, TimeUnit.SECONDS));
            assertEquals(1, tokens.size());
            assertEquals(bucket.get(), tokens.iterator().next());
            long before = bucket.remainTimeToLive();
            assertTrue(before > 0 && before <= TimeUnit.MINUTES.toMillis(5));
            assertEquals(bucket.get(), service.getTradeCode());
            assertTrue(bucket.remainTimeToLive() <= before, "reuse must not refresh TTL");
        } finally { workers.shutdownNow(); }
    }

    @Test
    @Timeout(10)
    void createsNewTokenAfterActualRedisExpiry() throws Exception {
        Long first = service.getTradeCode();
        assertTrue(bucket.expire(1, TimeUnit.MILLISECONDS));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (bucket.isExists() && System.nanoTime() < deadline) Thread.sleep(5);
        assertFalse(bucket.isExists());
        Long next = service.getTradeCode();
        assertNotEquals(first, next);
        assertEquals(next, bucket.get());
        assertTrue(bucket.remainTimeToLive() > 0);
    }

    @Test
    void railwayTokenReusesTtlAndOldCleanupPreservesReplacement() {
        String key = "rail:stock:token:it:" + UUID.randomUUID();
        RBucket<Long> railBucket = redis.getBucket(key);
        try {
            Long first = TradeCoordination.issue(redis, key);
            long ttl = railBucket.remainTimeToLive();
            assertTrue(ttl > 0 && ttl <= TimeUnit.MINUTES.toMillis(5));
            assertEquals(first, TradeCoordination.issue(redis, key));
            assertTrue(railBucket.remainTimeToLive() <= ttl);
            railBucket.delete();
            Long replacement = TradeCoordination.issue(redis, key);
            assertNotEquals(first, replacement);
            TradeCoordination.consumeAfterCommit(redis, key, first);
            assertEquals(replacement, railBucket.get());
        } finally { railBucket.delete(); }
    }

    private void initUser() {
        UserPO user = new UserPO(); user.setId(userId); RequestContextUtil.initUser(user);
    }
}
