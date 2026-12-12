package com.life.bank.palm.service.benefit.constant;

public final class BenefitCacheKeys {

    private static final String ACTIVITY_CACHE_PREFIX = "cache:benefit:activity:";
    private static final String ACTIVITY_CACHE_LOCK_PREFIX = "lock:cache:benefit:activity:";
    private static final String ACTIVITY_STOCK_PREFIX = "benefit:stock:";
    private static final String ACTIVITY_META_PREFIX = "benefit:meta:";
    private static final String ACTIVITY_CLAIMED_PREFIX = "benefit:claimed:";
    private static final String CLAIM_STATUS_PREFIX = "benefit:claim:status:";
    private static final String CLAIM_EVENT_INDEX_PREFIX = "benefit:claim:event:";
    private static final String CLAIM_RATE_LIMIT_PREFIX = "ratelimit:benefit:";

    private BenefitCacheKeys() {
    }

    public static String activity(Long activityId) {
        return ACTIVITY_CACHE_PREFIX + activityId;
    }

    public static String activityLock(Long activityId) {
        return ACTIVITY_CACHE_LOCK_PREFIX + activityId;
    }

    public static String activityStock(Long activityId) {
        return ACTIVITY_STOCK_PREFIX + activityId;
    }

    public static String activityMeta(Long activityId) {
        return ACTIVITY_META_PREFIX + activityId;
    }

    public static String activityClaimed(Long activityId) {
        return ACTIVITY_CLAIMED_PREFIX + activityId;
    }

    public static String claimStatus(String eventId) {
        return CLAIM_STATUS_PREFIX + eventId;
    }

    public static String claimEventIndex(Long activityId) {
        return CLAIM_EVENT_INDEX_PREFIX + activityId;
    }

    public static String claimRateLimit(Long activityId) {
        return CLAIM_RATE_LIMIT_PREFIX + activityId;
    }
}
