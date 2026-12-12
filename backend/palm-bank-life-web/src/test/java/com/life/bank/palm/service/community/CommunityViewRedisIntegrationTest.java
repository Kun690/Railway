package com.life.bank.palm.service.community;

import com.life.bank.palm.service.community.config.CommunityViewProperties;
import org.junit.jupiter.api.*;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.config.Config;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

/** Explicit isolated Redis only. Deletes only random keys owned by this test. */
class CommunityViewRedisIntegrationTest {
    static RedissonClient redis;
    CommunityViewProperties properties; CommunityViewGate gate;
    int user; Set<String> owned = new HashSet<>();
    @BeforeAll static void connect() {
        String address = System.getProperty("it.view.redis.address"); assumeTrue(address != null);
        assertEquals("redis://127.0.0.1:16379", address, "只允许隔离 Redis 16379");
        Config config = new Config(); config.useSingleServer().setAddress(address).setDatabase(14);
        redis = Redisson.create(config);
    }
    @AfterAll static void close() { if (redis != null) redis.shutdown(); }
    @BeforeEach void setup() {
        user = 300000000 + new Random().nextInt(100000000);
        properties = new CommunityViewProperties(); properties.setPermitsPerWindow(5); properties.setRateWindowSeconds(1);
        gate = new CommunityViewGate(redis, properties); owned.add(CommunityViewGate.key(user));
    }
    @AfterEach void clean() { redis.getKeys().delete(owned.toArray(new String[0])); }
    @Test void neverExceedsLimitUnderConcurrency() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(12); List<Future<String>> results = new ArrayList<>();
        properties.setRateWindowSeconds(60); CountDownLatch start = new CountDownLatch(1);
        try {
            for (int i = 0; i < 30; i++) results.add(pool.submit(() -> { start.await(); return gate.acquire(user); }));
            start.countDown(); int accepted = 0;
            for (Future<String> result : results) if (result.get(10, TimeUnit.SECONDS) == null) accepted++;
            assertEquals(5, accepted);
            assertEquals("5", redis.getBucket(CommunityViewGate.key(user), StringCodec.INSTANCE).get());
            assertTrue(redis.getBucket(CommunityViewGate.key(user)).remainTimeToLive() > 0);
        } finally { pool.shutdownNow(); }
    }
    @Test void windowExpiresAndDenialsDoNotExtendIt() throws Exception {
        for (int i = 0; i < 5; i++) assertNull(gate.acquire(user));
        long before = redis.getBucket(CommunityViewGate.key(user)).remainTimeToLive();
        Thread.sleep(100); assertEquals("RATE_LIMITED", gate.acquire(user));
        assertTrue(redis.getBucket(CommunityViewGate.key(user)).remainTimeToLive() < before);
        Thread.sleep(1100); assertNull(gate.acquire(user));
    }
    @Test void otherViewerHasIndependentBudget() {
        properties.setRateWindowSeconds(60);
        for (int i = 0; i < 5; i++) assertNull(gate.acquire(user));
        assertEquals("RATE_LIMITED", gate.acquire(user)); owned.add(CommunityViewGate.key(user + 1));
        assertNull(gate.acquire(user + 1));
    }
    @Test void redisExceptionFailsClosedWithoutLeakingDetails() {
        RedissonClient broken = mock(RedissonClient.class);
        when(broken.getScript(StringCodec.INSTANCE)).thenThrow(new IllegalStateException("isolated unavailable"));
        assertEquals("TEMPORARILY_UNAVAILABLE", new CommunityViewGate(broken, properties).acquire(user));
    }
}
