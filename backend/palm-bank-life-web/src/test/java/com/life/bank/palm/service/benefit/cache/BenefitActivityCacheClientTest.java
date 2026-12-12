package com.life.bank.palm.service.benefit.cache;

import com.alibaba.fastjson.JSON;
import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.benefit.pojo.AiBenefitActivityPO;
import com.life.bank.palm.service.benefit.config.BenefitCacheProperties;
import com.life.bank.palm.service.benefit.constant.BenefitCacheKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RBucket;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.redisson.client.codec.StringCodec;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BenefitActivityCacheClientTest {

    @Mock
    private RedissonClient redissonClient;
    @Mock
    private RBucket<String> detailBucket;
    @Mock
    private RBucket<String> stockBucket;
    @Mock
    private RBucket<String> metaBucket;
    @Mock
    private RLock rebuildLock;

    private BenefitCacheProperties properties;
    private BenefitActivityCacheClient cacheClient;

    @BeforeEach
    void setUp() {
        properties = new BenefitCacheProperties();
        properties.setActivityTtlMinutes(30);
        properties.setActivityTtlJitterMinutes(10);
        properties.setNullTtlMinutes(3);
        properties.setLockWaitMillis(20);
        properties.setLockLeaseSeconds(10);
        properties.setRebuildRetryTimes(20);
        properties.setRebuildRetryIntervalMillis(10);
        properties.setPostEndTtlHours(24);
        properties.setWarmupLookAheadMinutes(30);
        properties.validate();
        cacheClient = new BenefitActivityCacheClient(redissonClient, properties);
    }

    @Test
    void shouldReturnEntityCacheHitWithoutDatabaseAccess() {
        AiBenefitActivityPO activity = activity(1L);
        when(redissonClient.<String>getBucket(BenefitCacheKeys.activity(1L), StringCodec.INSTANCE))
                .thenReturn(detailBucket);
        when(detailBucket.get()).thenReturn(JSON.toJSONString(activity));
        AtomicInteger loads = new AtomicInteger();

        AiBenefitActivityPO result = cacheClient.getActivity(1L, () -> {
            loads.incrementAndGet();
            return null;
        });

        assertEquals(activity.getId(), result.getId());
        assertEquals(0, loads.get());
        verify(redissonClient, never()).getLock(anyString());
    }

    @Test
    void shouldReturnNullCacheHitWithoutDatabaseAccess() {
        when(redissonClient.<String>getBucket(BenefitCacheKeys.activity(2L), StringCodec.INSTANCE))
                .thenReturn(detailBucket);
        when(detailBucket.get()).thenReturn(BenefitActivityCacheClient.NULL_CACHE_VALUE);
        AtomicInteger loads = new AtomicInteger();

        AiBenefitActivityPO result = cacheClient.getActivity(2L, () -> {
            loads.incrementAndGet();
            return activity(2L);
        });

        assertNull(result);
        assertEquals(0, loads.get());
    }

    @Test
    void shouldRebuildEntityWithRandomizedTtlAfterDoubleCheck() throws InterruptedException {
        AiBenefitActivityPO activity = activity(3L);
        when(redissonClient.<String>getBucket(BenefitCacheKeys.activity(3L), StringCodec.INSTANCE))
                .thenReturn(detailBucket);
        when(detailBucket.get()).thenReturn(null);
        when(redissonClient.getLock(BenefitCacheKeys.activityLock(3L))).thenReturn(rebuildLock);
        when(rebuildLock.tryLock(0L, 10L, TimeUnit.SECONDS)).thenReturn(true);
        when(rebuildLock.isHeldByCurrentThread()).thenReturn(true);

        AiBenefitActivityPO result = cacheClient.getActivity(3L, () -> activity);

        assertSame(activity, result);
        ArgumentCaptor<Long> ttlCaptor = ArgumentCaptor.forClass(Long.class);
        verify(detailBucket).set(anyString(), ttlCaptor.capture(), eq(TimeUnit.MINUTES));
        assertTrue(ttlCaptor.getValue() >= 30L && ttlCaptor.getValue() <= 40L);
        verify(rebuildLock).unlock();
    }

    @Test
    void shouldCacheMissingActivityWithShortTtl() throws InterruptedException {
        when(redissonClient.<String>getBucket(BenefitCacheKeys.activity(4L), StringCodec.INSTANCE))
                .thenReturn(detailBucket);
        when(detailBucket.get()).thenReturn(null);
        when(redissonClient.getLock(BenefitCacheKeys.activityLock(4L))).thenReturn(rebuildLock);
        when(rebuildLock.tryLock(0L, 10L, TimeUnit.SECONDS)).thenReturn(true);
        when(rebuildLock.isHeldByCurrentThread()).thenReturn(true);

        assertNull(cacheClient.getActivity(4L, () -> null));

        verify(detailBucket).set(BenefitActivityCacheClient.NULL_CACHE_VALUE,
                3L, TimeUnit.MINUTES);
    }

    @Test
    void shouldUseSingleFlightWhenConcurrentRequestsMissCache() throws Exception {
        properties.setRebuildRetryTimes(50);
        properties.setRebuildRetryIntervalMillis(5);
        AtomicReference<String> cachedJson = new AtomicReference<>();
        ReentrantLock localLock = new ReentrantLock();
        AtomicInteger databaseLoads = new AtomicInteger();
        AiBenefitActivityPO activity = activity(5L);

        when(redissonClient.<String>getBucket(BenefitCacheKeys.activity(5L), StringCodec.INSTANCE))
                .thenReturn(detailBucket);
        when(detailBucket.get()).thenAnswer(invocation -> cachedJson.get());
        doAnswer(invocation -> {
            cachedJson.set(invocation.getArgument(0));
            return null;
        }).when(detailBucket).set(anyString(), anyLong(), eq(TimeUnit.MINUTES));
        when(redissonClient.getLock(BenefitCacheKeys.activityLock(5L))).thenReturn(rebuildLock);
        when(rebuildLock.tryLock(anyLong(), anyLong(), any(TimeUnit.class)))
                .thenAnswer(invocation -> localLock.tryLock(
                        invocation.<Long>getArgument(0), invocation.<TimeUnit>getArgument(2)));
        when(rebuildLock.isHeldByCurrentThread()).thenAnswer(invocation -> localLock.isHeldByCurrentThread());
        doAnswer(invocation -> {
            localLock.unlock();
            return null;
        }).when(rebuildLock).unlock();

        int threadCount = 12;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<AiBenefitActivityPO>> futures = new ArrayList<>();
        try {
            for (int index = 0; index < threadCount; index++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return cacheClient.getActivity(5L, () -> {
                        databaseLoads.incrementAndGet();
                        try {
                            Thread.sleep(80L);
                        } catch (InterruptedException interruptedException) {
                            Thread.currentThread().interrupt();
                        }
                        return activity;
                    });
                }));
            }
            start.countDown();
            for (Future<AiBenefitActivityPO> future : futures) {
                assertEquals(5L, future.get(5, TimeUnit.SECONDS).getId());
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, databaseLoads.get());
    }

    @Test
    void shouldNotOverwriteDeductedStockDuringRepeatedPreheat() {
        AiBenefitActivityPO activity = activity(6L);
        when(redissonClient.<String>getBucket(BenefitCacheKeys.activity(6L), StringCodec.INSTANCE))
                .thenReturn(detailBucket);
        when(redissonClient.<String>getBucket(BenefitCacheKeys.activityStock(6L), StringCodec.INSTANCE))
                .thenReturn(stockBucket);
        when(redissonClient.<String>getBucket(BenefitCacheKeys.activityMeta(6L), StringCodec.INSTANCE))
                .thenReturn(metaBucket);
        when(stockBucket.trySet(eq("100"), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(false);

        cacheClient.preheatActivity(activity);

        verify(stockBucket).trySet(eq("100"), anyLong(), eq(TimeUnit.SECONDS));
        verify(stockBucket).expire(anyLong(), eq(TimeUnit.SECONDS));
        verify(stockBucket, never()).set(anyString(), anyLong(), any(TimeUnit.class));
        verify(metaBucket).set(anyString(), anyLong(), eq(TimeUnit.SECONDS));
    }

    @Test
    void shouldFallBackToDatabaseWhenRedisIsUnavailable() {
        when(redissonClient.<String>getBucket(BenefitCacheKeys.activity(7L), StringCodec.INSTANCE))
                .thenReturn(detailBucket);
        when(detailBucket.get()).thenThrow(new RedisException("redis down"));
        AiBenefitActivityPO activity = activity(7L);

        assertSame(activity, cacheClient.getActivity(7L, () -> activity));
    }

    @Test
    void shouldBoundLockWaitInMillisecondsAndNeverUnlockAnotherOwner() throws Exception {
        prepareRetryPath(8L);
        when(rebuildLock.tryLock(20L, 10000L, TimeUnit.MILLISECONDS)).thenReturn(false);
        AtomicInteger loads = new AtomicInteger();

        CommonBizException exception = assertThrows(CommonBizException.class,
                () -> cacheClient.getActivity(8L, () -> {
                    loads.incrementAndGet();
                    return activity(8L);
                }));

        assertEquals("活动信息加载中，请稍后重试", exception.getMessage());
        assertEquals(0, loads.get());
        verify(rebuildLock).tryLock(20L, 10000L, TimeUnit.MILLISECONDS);
        verify(rebuildLock, never()).unlock();
    }

    @Test
    void shouldRebuildAfterRetryUsingMillisecondWaitAndConvertedLease() throws Exception {
        prepareRetryPath(9L);
        when(rebuildLock.tryLock(20L, 10000L, TimeUnit.MILLISECONDS)).thenReturn(true);
        when(rebuildLock.isHeldByCurrentThread()).thenReturn(true);
        AtomicInteger loads = new AtomicInteger();
        AiBenefitActivityPO expected = activity(9L);

        assertSame(expected, cacheClient.getActivity(9L, () -> {
            loads.incrementAndGet();
            return expected;
        }));

        assertEquals(1, loads.get());
        verify(rebuildLock).tryLock(20L, 10000L, TimeUnit.MILLISECONDS);
        verify(rebuildLock).unlock();
    }

    @Test
    void shouldReleaseAcquiredRetryLockWhenDatabaseLoaderFails() throws Exception {
        prepareRetryPath(10L);
        when(rebuildLock.tryLock(20L, 10000L, TimeUnit.MILLISECONDS)).thenReturn(true);
        when(rebuildLock.isHeldByCurrentThread()).thenReturn(true);
        IllegalStateException databaseFailure = new IllegalStateException("forced loader failure");

        assertSame(databaseFailure, assertThrows(IllegalStateException.class,
                () -> cacheClient.getActivity(10L, () -> { throw databaseFailure; })));

        verify(rebuildLock).unlock();
    }

    @Test
    void shouldRestoreInterruptFlagWithoutUnlockingUnacquiredRetryLock() throws Exception {
        prepareRetryPath(11L);
        when(rebuildLock.tryLock(20L, 10000L, TimeUnit.MILLISECONDS))
                .thenThrow(new InterruptedException("forced lock interruption"));
        AtomicInteger loads = new AtomicInteger();
        try {
            CommonBizException exception = assertThrows(CommonBizException.class,
                    () -> cacheClient.getActivity(11L, () -> {
                        loads.incrementAndGet();
                        return activity(11L);
                    }));

            assertEquals("活动信息加载被中断，请重试", exception.getMessage());
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(0, loads.get());
            verify(rebuildLock, never()).unlock();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void shouldReturnCacheBuiltBySlowOwnerDuringRetryWithoutAcquiringAgain() throws Exception {
        prepareRetryPath(12L);
        properties.setRebuildRetryTimes(2);
        AiBenefitActivityPO expected = activity(12L);
        when(detailBucket.get()).thenReturn(null, null, JSON.toJSONString(expected));
        AtomicInteger loads = new AtomicInteger();

        assertEquals(12L, cacheClient.getActivity(12L, () -> {
            loads.incrementAndGet();
            return expected;
        }).getId());

        assertEquals(0, loads.get());
        verify(rebuildLock, never()).tryLock(anyLong(), anyLong(), eq(TimeUnit.MILLISECONDS));
        verify(rebuildLock, never()).unlock();
    }

    private void prepareRetryPath(Long activityId) throws InterruptedException {
        properties.setRebuildRetryTimes(1);
        properties.setRebuildRetryIntervalMillis(1L);
        when(redissonClient.<String>getBucket(BenefitCacheKeys.activity(activityId), StringCodec.INSTANCE))
                .thenReturn(detailBucket);
        when(detailBucket.get()).thenReturn(null);
        when(redissonClient.getLock(BenefitCacheKeys.activityLock(activityId))).thenReturn(rebuildLock);
        when(rebuildLock.tryLock(0L, 10L, TimeUnit.SECONDS)).thenReturn(false);
    }

    private AiBenefitActivityPO activity(Long id) {
        AiBenefitActivityPO activity = new AiBenefitActivityPO();
        activity.setId(id);
        activity.setActivityName("AI benefit");
        activity.setStatus(1);
        activity.setTotalStock(100);
        activity.setAvailableStock(100);
        activity.setQuotaAmount(10);
        activity.setBeginTime(new Date(System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(10)));
        activity.setEndTime(new Date(System.currentTimeMillis() + TimeUnit.HOURS.toMillis(2)));
        activity.setVersion(0);
        return activity;
    }
}
