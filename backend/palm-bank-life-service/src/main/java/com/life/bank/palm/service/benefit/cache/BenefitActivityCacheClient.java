package com.life.bank.palm.service.benefit.cache;

import com.alibaba.fastjson.JSON;
import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.benefit.pojo.AiBenefitActivityPO;
import com.life.bank.palm.service.benefit.config.BenefitCacheProperties;
import com.life.bank.palm.service.benefit.constant.BenefitCacheKeys;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBucket;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Component;

import java.util.Date;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 活动缓存唯一访问入口：空值缓存、互斥重建、随机 TTL 和预热都集中在此处。
 */
@Slf4j
@Component
public class BenefitActivityCacheClient {

    static final String NULL_CACHE_VALUE = "__NULL_ACTIVITY__";

    private final RedissonClient redissonClient;
    private final BenefitCacheProperties properties;

    public BenefitActivityCacheClient(RedissonClient redissonClient, BenefitCacheProperties properties) {
        this.redissonClient = redissonClient;
        this.properties = properties;
    }

    public AiBenefitActivityPO getActivity(Long activityId, Supplier<AiBenefitActivityPO> databaseLoader) {
        try {
            CacheLookup cached = readActivity(activityId);
            if (cached.hit) {
                log.debug("活动缓存命中，activityId={}，valueType={}",
                        activityId, cached.activity == null ? "NULL" : "ENTITY");
                return cached.activity;
            }
            log.debug("活动缓存未命中，activityId={}", activityId);
            return rebuildActivity(activityId, databaseLoader);
        } catch (RedisException redisException) {
            log.warn("活动缓存不可用，受控回源数据库，activityId={}，error={}",
                    activityId, redisException.toString());
            return databaseLoader.get();
        }
    }

    public Integer getDisplayStock(AiBenefitActivityPO activity) {
        try {
            String stock = stringBucket(BenefitCacheKeys.activityStock(activity.getId())).get();
            return stock == null ? activity.getAvailableStock() : Integer.valueOf(stock);
        } catch (RedisException | NumberFormatException cacheException) {
            log.warn("活动库存缓存读取失败，使用数据库展示库存，activityId={}",
                    activity.getId(), cacheException);
            return activity.getAvailableStock();
        }
    }

    /**
     * 预热可重复执行。库存使用 trySet，已存在的有效扣减绝不会被数据库库存覆盖。
     */
    public void preheatActivity(AiBenefitActivityPO activity) {
        validateActivityForCache(activity);
        try {
            writeActivity(activity);
            long lifecycleTtlSeconds = lifecycleTtlSeconds(activity.getEndTime());

            RBucket<String> stockBucket = stringBucket(
                    BenefitCacheKeys.activityStock(activity.getId()));
            boolean initialized = stockBucket.trySet(
                    String.valueOf(activity.getAvailableStock()), lifecycleTtlSeconds, TimeUnit.SECONDS);
            if (!initialized) {
                stockBucket.expire(lifecycleTtlSeconds, TimeUnit.SECONDS);
            }

            BenefitActivityMeta meta = new BenefitActivityMeta(
                    activity.getId(),
                    activity.getStatus(),
                    activity.getBeginTime().getTime(),
                    activity.getEndTime().getTime());
            stringBucket(BenefitCacheKeys.activityMeta(activity.getId()))
                    .set(JSON.toJSONString(meta), lifecycleTtlSeconds, TimeUnit.SECONDS);
            log.info("活动缓存预热完成，activityId={}，stockInitialized={}",
                    activity.getId(), initialized);
        } catch (RedisException redisException) {
            log.error("活动缓存预热失败，activityId={}，error={}",
                    activity.getId(), redisException.toString());
            throw new CommonBizException("活动缓存预热失败");
        }
    }

    public void evictActivity(Long activityId) {
        try {
            stringBucket(BenefitCacheKeys.activity(activityId)).delete();
            stringBucket(BenefitCacheKeys.activityMeta(activityId)).delete();
        } catch (RedisException redisException) {
            log.error("活动缓存删除失败，activityId={}，cacheKey={}",
                    activityId, BenefitCacheKeys.activity(activityId), redisException);
        }
    }

    private AiBenefitActivityPO rebuildActivity(Long activityId,
                                                 Supplier<AiBenefitActivityPO> databaseLoader) {
        RLock lock = redissonClient.getLock(BenefitCacheKeys.activityLock(activityId));
        boolean acquired = false;
        try {
            acquired = lock.tryLock(0L, properties.getLockLeaseSeconds(), TimeUnit.SECONDS);
            if (acquired) {
                return rebuildWhileHoldingLock(activityId, databaseLoader);
            }
            return waitForRebuild(activityId, databaseLoader, lock);
        } catch (InterruptedException interruptedException) {
            Thread.currentThread().interrupt();
            throw new CommonBizException("活动信息加载被中断，请重试");
        } finally {
            if (acquired && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private AiBenefitActivityPO waitForRebuild(Long activityId,
                                                Supplier<AiBenefitActivityPO> databaseLoader,
                                                RLock lock) throws InterruptedException {
        for (int attempt = 0; attempt < properties.getRebuildRetryTimes(); attempt++) {
            Thread.sleep(properties.getRebuildRetryIntervalMillis());
            CacheLookup cached = readActivity(activityId);
            if (cached.hit) {
                return cached.activity;
            }
        }

        boolean acquired = lock.tryLock(properties.getLockWaitMillis(),
                TimeUnit.SECONDS.toMillis(properties.getLockLeaseSeconds()), TimeUnit.MILLISECONDS);
        if (!acquired) {
            throw new CommonBizException("活动信息加载中，请稍后重试");
        }
        try {
            return rebuildWhileHoldingLock(activityId, databaseLoader);
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private AiBenefitActivityPO rebuildWhileHoldingLock(
            Long activityId, Supplier<AiBenefitActivityPO> databaseLoader) {
        CacheLookup doubleCheck = readActivity(activityId);
        if (doubleCheck.hit) {
            return doubleCheck.activity;
        }

        AiBenefitActivityPO activity = databaseLoader.get();
        if (activity == null) {
            stringBucket(BenefitCacheKeys.activity(activityId))
                    .set(NULL_CACHE_VALUE, properties.getNullTtlMinutes(), TimeUnit.MINUTES);
            log.info("活动空值缓存重建完成，activityId={}", activityId);
            return null;
        }
        writeActivity(activity);
        log.info("活动实体缓存重建完成，activityId={}", activityId);
        return activity;
    }

    private CacheLookup readActivity(Long activityId) {
        RBucket<String> bucket = stringBucket(BenefitCacheKeys.activity(activityId));
        String serialized = bucket.get();
        if (serialized == null) {
            return CacheLookup.miss();
        }
        if (NULL_CACHE_VALUE.equals(serialized)) {
            return CacheLookup.hit(null);
        }
        try {
            AiBenefitActivityPO activity = JSON.parseObject(serialized, AiBenefitActivityPO.class);
            if (activity == null || !activityId.equals(activity.getId())) {
                bucket.delete();
                return CacheLookup.miss();
            }
            return CacheLookup.hit(activity);
        } catch (RuntimeException parseException) {
            log.warn("活动缓存内容损坏，删除后重建，activityId={}", activityId, parseException);
            bucket.delete();
            return CacheLookup.miss();
        }
    }

    private void writeActivity(AiBenefitActivityPO activity) {
        long jitter = properties.getActivityTtlJitterMinutes() == 0
                ? 0
                : ThreadLocalRandom.current().nextLong(
                        properties.getActivityTtlJitterMinutes() + 1);
        long ttlMinutes = properties.getActivityTtlMinutes() + jitter;
        stringBucket(BenefitCacheKeys.activity(activity.getId()))
                .set(JSON.toJSONString(activity), ttlMinutes, TimeUnit.MINUTES);
    }

    private RBucket<String> stringBucket(String key) {
        return redissonClient.getBucket(key, StringCodec.INSTANCE);
    }

    private long lifecycleTtlSeconds(Date endTime) {
        long postEndMillis = TimeUnit.HOURS.toMillis(properties.getPostEndTtlHours());
        long remainingMillis = endTime.getTime() - System.currentTimeMillis() + postEndMillis;
        return Math.max(60L, TimeUnit.MILLISECONDS.toSeconds(remainingMillis));
    }

    private void validateActivityForCache(AiBenefitActivityPO activity) {
        if (activity == null || activity.getId() == null || activity.getStatus() == null
                || activity.getAvailableStock() == null || activity.getBeginTime() == null
                || activity.getEndTime() == null) {
            throw new CommonBizException("活动预热数据不完整");
        }
    }

    private static final class CacheLookup {
        private final boolean hit;
        private final AiBenefitActivityPO activity;

        private CacheLookup(boolean hit, AiBenefitActivityPO activity) {
            this.hit = hit;
            this.activity = activity;
        }

        private static CacheLookup hit(AiBenefitActivityPO activity) {
            return new CacheLookup(true, activity);
        }

        private static CacheLookup miss() {
            return new CacheLookup(false, null);
        }
    }
}
