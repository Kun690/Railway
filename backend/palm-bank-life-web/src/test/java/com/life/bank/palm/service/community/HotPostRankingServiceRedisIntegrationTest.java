package com.life.bank.palm.service.community;

import com.life.bank.palm.dao.community.mapper.CommunityPostHeatEventMapper;
import com.life.bank.palm.dao.community.mapper.CommunityPostMapper;
import com.life.bank.palm.dao.community.pojo.CommunityPostHeatEventPO;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.service.community.bo.HotPostRankBO;
import com.life.bank.palm.service.community.config.HotPostProperties;
import com.life.bank.palm.service.community.constant.HotPostCacheKeys;
import com.life.bank.palm.service.community.enums.HotPostEventTypeEnum;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.Redisson;
import org.redisson.api.RScoredSortedSet;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.config.Config;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/**
 * 使用 -Dit.redis.address=redis://127.0.0.1:6379 显式启用真实 Redis P4 验证。
 */
class HotPostRankingServiceRedisIntegrationTest {

    private static final ZoneId ZONE_ID = ZoneId.of("Asia/Shanghai");
    private static final LocalDate TEST_DATE = LocalDate.of(2026, 9, 25);

    private static RedissonClient redissonClient;
    private static CommunityPostMapper communityPostMapper;
    private static CommunityPostHeatEventMapper communityPostHeatEventMapper;
    private static HotPostRankingService service;
    private static HotPostProperties properties;

    @BeforeAll
    static void setUpRedis() {
        String redisAddress = System.getProperty("it.redis.address");
        assumeTrue(StringUtils.isNotBlank(redisAddress), "未配置独立 Redis 集成测试地址");
        Config config = new Config();
        config.useSingleServer()
                .setAddress(redisAddress)
                .setDatabase(13)
                .setConnectionMinimumIdleSize(2)
                .setConnectionPoolSize(8);
        redissonClient = Redisson.create(config);
        communityPostMapper = mock(CommunityPostMapper.class);
        communityPostHeatEventMapper = mock(CommunityPostHeatEventMapper.class);
        properties = new HotPostProperties();
        properties.validate();
        Clock clock = Clock.fixed(Instant.parse("2026-09-25T02:00:00Z"), ZONE_ID);
        service = new HotPostRankingService(redissonClient, communityPostMapper,
                communityPostHeatEventMapper, properties, Runnable::run, clock);
    }

    @BeforeEach
    void cleanBefore() {
        reset(communityPostMapper);
        reset(communityPostHeatEventMapper);
        deleteRankingKeys();
    }

    @AfterEach
    void cleanAfter() {
        deleteRankingKeys();
    }

    @AfterAll
    static void tearDownRedis() {
        if (redissonClient != null) {
            redissonClient.shutdown();
        }
    }

    @Test
    void shouldAtomicallyAddSubtractClampAndExpireBothRankings() {
        service.recordViewAfterCommit(101L);
        service.recordLikeAfterCommit(101L, true);
        service.recordCollectAfterCommit(101L, true);
        service.recordCommentAfterCommit(101L, true);

        assertEquals(12.1D, score(daily(), "101"), 0.0001D);
        assertEquals(12.1D, score(weekly(), "101"), 0.0001D);
        assertTtl(daily(), properties.getDailyRetentionDays());
        assertTtl(weekly(), properties.getWeeklyRetentionDays());

        service.recordCollectAfterCommit(101L, false);
        service.recordLikeAfterCommit(101L, false);
        service.recordCommentAfterCommit(101L, false);
        service.recordViewAfterCommit(101L);
        service.recordLikeAfterCommit(101L, false);

        assertNull(score(daily(), "101"));
        assertNull(score(weekly(), "101"));
    }

    @Test
    void shouldReturnTopNKeepTiesAndCleanMissingPosts() {
        service.recordCollectAfterCommit(102L, true);
        service.recordCollectAfterCommit(103L, true);
        service.recordLikeAfterCommit(101L, true);
        service.recordCollectAfterCommit(999L, true);
        service.recordCommentAfterCommit(999L, true);
        when(communityPostMapper.selectByIdIn(anyCollection()))
                .thenAnswer(invocation -> postsExcept(invocation.getArgument(0), 999L));

        List<HotPostRankBO> result = service.getHotPosts("daily", 4);

        assertEquals(3, result.size());
        assertEquals(5D, result.get(0).getHeatScore());
        assertEquals(5D, result.get(1).getHeatScore());
        Set<Long> tiedIds = result.subList(0, 2).stream()
                .map(item -> item.getPost().getId()).collect(Collectors.toSet());
        assertEquals(new HashSet<>(Arrays.asList(102L, 103L)), tiedIds);
        assertEquals(3D, result.get(2).getHeatScore());
        assertEquals(4, result.get(2).getRank());
        assertNull(score(daily(), "999"));
    }

    @Test
    void shouldRebuildMissingRankingFromDurableEvents() {
        List<CommunityPostHeatEventPO> events = Arrays.asList(
                event(1L, 201L, HotPostEventTypeEnum.VIEW, 10),
                event(2L, 201L, HotPostEventTypeEnum.LIKE, 1),
                event(3L, 202L, HotPostEventTypeEnum.COLLECT, 1),
                event(4L, 202L, HotPostEventTypeEnum.COMMENT, 1),
                event(5L, 203L, HotPostEventTypeEnum.LIKE, -1));
        when(communityPostHeatEventMapper.selectSince(any(Date.class))).thenReturn(events);
        when(communityPostMapper.selectByIdIn(anyCollection()))
                .thenReturn(Arrays.asList(post(201L), post(202L)));

        assertEquals(2, service.rebuild("daily"));
        List<HotPostRankBO> result = service.getHotPosts("daily", 10);

        assertEquals(Arrays.asList(202L, 201L), result.stream()
                .map(item -> item.getPost().getId()).collect(Collectors.toList()));
        assertEquals(9D, result.get(0).getHeatScore());
        assertEquals(4D, result.get(1).getHeatScore());
        assertTtl(daily(), properties.getDailyRetentionDays());
    }

    private static List<CommunityPostPO> postsExcept(Collection<Long> ids, long excludedId) {
        return ids.stream().filter(id -> id != excludedId).map(HotPostRankingServiceRedisIntegrationTest::post)
                .collect(Collectors.toList());
    }

    private static CommunityPostPO post(long id) {
        CommunityPostPO post = new CommunityPostPO();
        post.setId(id);
        post.setTitle("post-" + id);
        return post;
    }

    private static CommunityPostHeatEventPO event(long id, long postId,
                                                   HotPostEventTypeEnum type, int delta) {
        CommunityPostHeatEventPO event = new CommunityPostHeatEventPO();
        event.setId(id);
        event.setPostId(postId);
        event.setEventType(type.getCode());
        event.setEventDelta(delta);
        event.setOccurredAt(Date.from(TEST_DATE.atStartOfDay(ZONE_ID).toInstant()));
        return event;
    }

    private static Double score(String key, String member) {
        return redissonClient.<String>getScoredSortedSet(key, StringCodec.INSTANCE).getScore(member);
    }

    private static void assertTtl(String key, int days) {
        long ttl = redissonClient.getScoredSortedSet(key, StringCodec.INSTANCE).remainTimeToLive();
        assertTrue(ttl > 0L);
        assertTrue(ttl <= TimeUnit.DAYS.toMillis(days));
    }

    private static String daily() {
        return HotPostCacheKeys.daily(TEST_DATE);
    }

    private static String weekly() {
        return HotPostCacheKeys.weekly(TEST_DATE);
    }

    private static void deleteRankingKeys() {
        if (redissonClient != null) {
            redissonClient.getKeys().delete(daily(), weekly());
        }
    }
}
