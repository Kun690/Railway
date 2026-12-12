package com.life.bank.palm.service.community;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.community.mapper.CommunityPostHeatEventMapper;
import com.life.bank.palm.dao.community.mapper.CommunityPostMapper;
import com.life.bank.palm.dao.community.pojo.CommunityPostHeatEventPO;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.service.community.bo.HotPostRankBO;
import com.life.bank.palm.service.community.config.HotPostProperties;
import com.life.bank.palm.service.community.constant.HotPostCacheKeys;
import com.life.bank.palm.service.community.enums.HotPostEventTypeEnum;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RScoredSortedSet;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.redisson.client.codec.StringCodec;
import org.redisson.client.protocol.ScoredEntry;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HotPostRankingServiceTest {

    @Mock
    private RedissonClient redissonClient;
    @Mock
    private CommunityPostMapper communityPostMapper;
    @Mock
    private CommunityPostHeatEventMapper communityPostHeatEventMapper;
    @Mock
    private RScoredSortedSet<String> ranking;
    @Mock
    private RScript script;

    private HotPostRankingService service;

    @BeforeEach
    void setUp() {
        HotPostProperties properties = new HotPostProperties();
        properties.validate();
        Clock clock = Clock.fixed(Instant.parse("2026-09-25T02:00:00Z"), ZoneId.of("Asia/Shanghai"));
        service = new HotPostRankingService(redissonClient, communityPostMapper,
                communityPostHeatEventMapper, properties, Runnable::run, clock);
    }

    @AfterEach
    void clearTransactionState() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void shouldWriteRedisOnlyAfterTransactionCommit() {
        when(redissonClient.getScript(StringCodec.INSTANCE)).thenReturn(script);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();

        service.recordLikeAfterCommit(42L, true);

        verify(redissonClient, never()).getScript(StringCodec.INSTANCE);
        for (TransactionSynchronization synchronization
                : TransactionSynchronizationManager.getSynchronizations()) {
            synchronization.afterCommit();
        }
        verify(redissonClient).getScript(StringCodec.INSTANCE);
    }

    @Test
    void shouldKeepRedisOrderAndRemoveMissingPosts() {
        when(redissonClient.<String>getScoredSortedSet(anyString(), eq(StringCodec.INSTANCE)))
                .thenReturn(ranking);
        when(ranking.isExists()).thenReturn(true);
        ScoredEntry<String> first = entry("30", 20D);
        ScoredEntry<String> missing = entry("20", 15D);
        ScoredEntry<String> third = entry("10", 10D);
        when(ranking.entryRangeReversed(0, 2)).thenReturn(Arrays.asList(first, missing, third));
        when(communityPostMapper.selectByIdIn(anyCollection()))
                .thenReturn(Arrays.asList(post(10L), post(30L)));

        List<HotPostRankBO> result = service.getHotPosts("daily", 3);

        assertEquals(Arrays.asList(30L, 10L), Arrays.asList(
                result.get(0).getPost().getId(), result.get(1).getPost().getId()));
        assertEquals(1, result.get(0).getRank());
        assertEquals(3, result.get(1).getRank());
        verify(ranking).remove("20");
    }

    @Test
    void shouldFallBackToOrdinaryPostsWhenRedisIsUnavailable() {
        when(redissonClient.<String>getScoredSortedSet(anyString(), eq(StringCodec.INSTANCE)))
                .thenThrow(new RedisException("redis down"));
        when(communityPostMapper.search(null, 0L, 2))
                .thenReturn(Arrays.asList(post(9L), post(8L)));

        List<HotPostRankBO> result = service.getHotPosts("weekly", 2);

        assertEquals(Arrays.asList(9L, 8L), Arrays.asList(
                result.get(0).getPost().getId(), result.get(1).getPost().getId()));
        assertEquals(0D, result.get(0).getHeatScore());
    }

    @Test
    void shouldRejectInvalidRangeAndLimit() {
        assertThrows(CommonBizException.class, () -> service.getHotPosts("monthly", 10));
        assertThrows(CommonBizException.class, () -> service.getHotPosts("daily", 51));
    }

    @Test
    void shouldReplayHeatEventsInOrderAndClampAtZero() {
        List<CommunityPostHeatEventPO> events = Arrays.asList(
                event(1L, 42L, HotPostEventTypeEnum.LIKE, -1),
                event(2L, 42L, HotPostEventTypeEnum.VIEW, 10),
                event(3L, 42L, HotPostEventTypeEnum.LIKE, 1));

        Map<Long, Double> scores = service.replayScores(events);

        assertEquals(4D, scores.get(42L), 0.0001D);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void shouldUsePersistedEventTimeForDailyAndWeeklyKeys() {
        when(redissonClient.getScript(StringCodec.INSTANCE)).thenReturn(script);
        ZoneId zoneId = ZoneId.of("Asia/Shanghai");
        LocalDate eventDate = LocalDate.of(2026, 9, 24);
        Date occurredAt = Date.from(eventDate.atTime(23, 59).atZone(zoneId).toInstant());

        service.recordViewAfterCommit(42L, occurredAt);

        ArgumentCaptor<List> keys = ArgumentCaptor.forClass(List.class);
        verify(script).eval(eq(RScript.Mode.READ_WRITE), anyString(),
                eq(RScript.ReturnType.INTEGER), keys.capture(),
                eq("42"), eq("0.1"), anyString(), anyString());
        assertEquals(Arrays.asList(
                HotPostCacheKeys.daily(eventDate), HotPostCacheKeys.weekly(eventDate)),
                keys.getValue());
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
        return event;
    }

    @SuppressWarnings("unchecked")
    private static ScoredEntry<String> entry(String value, double score) {
        ScoredEntry<String> entry = mock(ScoredEntry.class);
        when(entry.getValue()).thenReturn(value);
        lenient().when(entry.getScore()).thenReturn(score);
        return entry;
    }
}
