package com.life.bank.palm.service.trade;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import org.redisson.api.RBucket;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public final class TradeCoordination {
    private static final Logger LOG = LoggerFactory.getLogger(TradeCoordination.class);
    private static final long TRADE_TOKEN_TTL_MINUTES = 5L;
    private static final int TRADE_TOKEN_CREATE_ATTEMPTS = 3;
    private static final long ACCOUNT_LOCK_WAIT_SECONDS = 2L;
    private static final long ACCOUNT_LOCK_LEASE_SECONDS = 10L;

    private TradeCoordination() {}

    public static Long issue(RedissonClient redis, String key) {
        RBucket<Long> codeCache = redis.getBucket(key);
        for (int attempt = 0; attempt < TRADE_TOKEN_CREATE_ATTEMPTS; attempt++) {
            Long existingCode = codeCache.get();
            if (existingCode != null) {
                return existingCode;
            }
            long candidate = SnowflakeIdUtils.nextId();
            // Atomic create-with-TTL: never overwrite another concurrent caller's valid token.
            if (codeCache.trySet(candidate, TRADE_TOKEN_TTL_MINUTES, TimeUnit.MINUTES)) {
                return candidate;
            }
            // Read the winner on the next iteration; if it expired/was consumed, retry creation.
        }
        Long winner = codeCache.get();
        if (winner != null) {
            return winner;
        }
        throw new CommonBizException("交易请求号生成繁忙，请稍后重试");
    }

    public static void consumeAfterCommit(RedissonClient redis, String key, Long token) {
        Runnable deleteAction = () -> {
            try {
                RBucket<Long> bucket = redis.getBucket(key);
                bucket.compareAndSet(token, null);
            } catch (RuntimeException cleanupFailure) {
                // DB 已完成交易，非关键清理不能将成功改报失败；TTL 与 request_no 幂等仍兜底。
                LOG.warn("交易令牌清理失败，保留交易结果并等待 TTL 过期", cleanupFailure);
            }
        };
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            deleteAction.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deleteAction.run();
            }
        });
    }

    public static <T> T withLocks(RedissonClient redis, String lockPattern, String subject,
                                  List<Integer> ids, Supplier<T> action) {
        List<Integer> sortedIds = ids.stream()
                .distinct()
                .sorted(Comparator.naturalOrder())
                .collect(Collectors.toList());
        List<RLock> acquiredLocks = new ArrayList<>();
        try {
            for (Integer id : sortedIds) {
                RLock lock = redis.getLock(String.format(lockPattern, id));
                boolean acquired = lock.tryLock(
                        ACCOUNT_LOCK_WAIT_SECONDS, ACCOUNT_LOCK_LEASE_SECONDS, TimeUnit.SECONDS);
                if (!acquired) {
                    throw new CommonBizException(subject + "操作繁忙，请稍后重试");
                }
                acquiredLocks.add(lock);
            }
            return action.get();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new CommonBizException(subject + "操作被中断，请重试");
        } finally {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                List<RLock> locksToRelease = new ArrayList<>(acquiredLocks);
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        releaseLocks(locksToRelease);
                    }
                });
            } else {
                releaseLocks(acquiredLocks);
            }
        }
    }

    private static void releaseLocks(List<RLock> locks) {
        for (int index = locks.size() - 1; index >= 0; index--) {
            RLock lock = locks.get(index);
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }
}
