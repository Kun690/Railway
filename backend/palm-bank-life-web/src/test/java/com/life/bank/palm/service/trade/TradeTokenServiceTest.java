package com.life.bank.palm.service.trade;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import com.life.bank.palm.service.snowflake.config.SnowflakeIdWorker;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TradeTokenServiceTest {
    private static final int USER_ID = 812346;
    @Mock private RedissonClient redis;
    @Mock private RBucket<Long> bucket;
    private TradeServiceReconciliationService service;

    @BeforeEach
    void setUp() {
        SnowflakeIdUtils.setSnowflakeIdWorker(new SnowflakeIdWorker(1, 1));
        service = new TradeServiceReconciliationService();
        ReflectionTestUtils.setField(service, "redissonClient", redis);
        when(redis.<Long>getBucket("trade:token:" + USER_ID)).thenReturn(bucket);
        initUser();
    }

    @AfterEach
    void cleanUp() { RequestContextUtil.clearContext(); }

    @Test
    void reusesExistingTokenWithoutExtendingOrOverwritingIt() {
        when(bucket.get()).thenReturn(123L);
        assertEquals(Long.valueOf(123), service.getTradeCode());
        verify(bucket).get(); verifyNoMoreInteractions(bucket);
    }

    @Test
    void createsWithTtlOnlyWhenAbsent() {
        when(bucket.trySet(anyLong(), eq(5L), eq(TimeUnit.MINUTES))).thenReturn(true);
        Long token = service.getTradeCode();
        assertNotNull(token);
        verify(bucket).trySet(token, 5L, TimeUnit.MINUTES);
        verify(bucket, never()).set(anyLong(), anyLong(), any(TimeUnit.class));
    }

    @Test
    void returnsWinnerInsteadOfLosingCandidate() {
        when(bucket.get()).thenReturn(null, 456L);
        assertEquals(Long.valueOf(456), service.getTradeCode());
        verify(bucket).trySet(anyLong(), eq(5L), eq(TimeUnit.MINUTES));
    }

    @Test
    void retriesIfWinnerExpiresBeforeRead() {
        when(bucket.get()).thenReturn(null);
        when(bucket.trySet(anyLong(), eq(5L), eq(TimeUnit.MINUTES))).thenReturn(false, true);
        assertNotNull(service.getTradeCode());
        verify(bucket, times(2)).trySet(anyLong(), eq(5L), eq(TimeUnit.MINUTES));
    }

    @Test
    void boundsRetriesInsteadOfReturningAnUnstoredCandidate() {
        assertThrows(CommonBizException.class, service::getTradeCode);
        verify(bucket, times(3)).trySet(anyLong(), eq(5L), eq(TimeUnit.MINUTES));
        verify(bucket, never()).set(anyLong(), anyLong(), any(TimeUnit.class));
    }

    @Test
    @Timeout(20)
    void concurrentEmptyReadsReturnTheSameStoredToken() throws Exception {
        int callers = 16;
        AtomicReference<Long> stored = new AtomicReference<>();
        AtomicInteger reads = new AtomicInteger();
        CountDownLatch emptyReads = new CountDownLatch(callers);
        when(bucket.get()).thenAnswer(call -> {
            if (reads.incrementAndGet() <= callers) {
                emptyReads.countDown();
                assertTrue(emptyReads.await(10, TimeUnit.SECONDS));
                return null;
            }
            return stored.get();
        });
        when(bucket.trySet(anyLong(), eq(5L), eq(TimeUnit.MINUTES)))
                .thenAnswer(call -> stored.compareAndSet(null, call.getArgument(0)));
        ExecutorService workers = Executors.newFixedThreadPool(callers);
        try {
            List<Future<Long>> futures = new ArrayList<>();
            for (int i = 0; i < callers; i++) futures.add(workers.submit(() -> {
                initUser();
                try { return service.getTradeCode(); } finally { RequestContextUtil.clearContext(); }
            }));
            Set<Long> returned = new HashSet<>();
            for (Future<Long> future : futures) returned.add(future.get(15, TimeUnit.SECONDS));
            assertEquals(1, returned.size());
            assertNotNull(stored.get());
            assertEquals(stored.get(), returned.iterator().next());
            verify(bucket, never()).set(anyLong(), anyLong(), any(TimeUnit.class));
        } finally { workers.shutdownNow(); }
    }

    private static void initUser() {
        UserPO user = new UserPO(); user.setId(USER_ID); RequestContextUtil.initUser(user);
    }
}
