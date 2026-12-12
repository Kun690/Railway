package com.life.bank.palm.service.community;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.community.mapper.*;
import com.life.bank.palm.dao.community.pojo.*;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.community.bo.PostViewBO;
import com.life.bank.palm.service.community.config.CommunityViewProperties;
import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import com.life.bank.palm.service.snowflake.config.SnowflakeIdWorker;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.junit.jupiter.api.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CommunityViewServiceTest {
    CommunityPostMapper posts; CommunityPostViewMapper views; CommunityPostHeatEventMapper events;
    HotPostRankingService hot; CommunityViewGate gate; CommunityViewService service;
    @BeforeEach void setup() {
        posts = mock(CommunityPostMapper.class); views = mock(CommunityPostViewMapper.class);
        events = mock(CommunityPostHeatEventMapper.class); hot = mock(HotPostRankingService.class); gate = mock(CommunityViewGate.class);
        service = new CommunityViewService(posts, views, events, hot, gate);
        UserPO user = new UserPO(); user.setId(7); RequestContextUtil.initUser(user);
        SnowflakeIdUtils.setSnowflakeIdWorker(new SnowflakeIdWorker(1, 1));
    }
    @AfterEach void cleanup() { RequestContextUtil.clearContext(); }
    void post(int author) {
        CommunityPostPO post = new CommunityPostPO(); post.setId(42L); post.setUserId(author); post.setViewCnt(3);
        when(posts.selectByPrimaryKey(42L)).thenReturn(post);
    }
    void acceptedWrites() {
        post(8); when(views.insert(eq(42L), eq(7), any())).thenReturn(1);
        when(posts.updateViewCntById(1, 42L)).thenReturn(1); when(events.insert(any())).thenReturn(1);
        when(views.currentViewCount(42L)).thenReturn(4);
    }
    @Test void countsOnceAndPersistsBeforeSchedulingHeat() {
        acceptedWrites(); PostViewBO result = service.recordView(42L);
        assertTrue(result.isCounted()); assertEquals(4, result.getViewCnt()); assertEquals("COUNTED", result.getReason());
        org.mockito.InOrder order = inOrder(views, posts, events, hot);
        order.verify(posts).selectByPrimaryKey(42L); order.verify(views).insert(eq(42L), eq(7), any());
        order.verify(posts).updateViewCntById(1, 42L); order.verify(events).insert(any());
        order.verify(hot).recordViewAfterCommit(eq(42L), any());
    }
    @Test void rejectsAnonymousWithoutRedisOrDatabase() {
        RequestContextUtil.clearContext(); assertThrows(CommonBizException.class, () -> service.recordView(42L));
        verifyNoInteractions(gate, posts, views, events, hot);
    }
    @Test void rejectsInvalidIdWithoutRedisOrDatabase() {
        assertThrows(CommonBizException.class, () -> service.recordView(0)); verifyNoInteractions(gate, posts, views);
    }
    @Test void rateLimitRejectsBeforeReadingFacts() {
        when(gate.acquire(7)).thenReturn("RATE_LIMITED"); PostViewBO result = service.recordView(42L);
        assertFalse(result.isCounted()); assertNull(result.getViewCnt()); verifyNoInteractions(posts, views, events, hot);
    }
    @Test void redisFailureFailsClosed() {
        when(gate.acquire(7)).thenReturn("TEMPORARILY_UNAVAILABLE"); assertEquals("TEMPORARILY_UNAVAILABLE", service.recordView(42L).getReason());
        verifyNoInteractions(posts, views, events, hot);
    }
    @Test void authorSelfViewDoesNotWrite() {
        post(7); assertEquals("SELF_VIEW", service.recordView(42L).getReason()); verifyNoInteractions(views, events, hot);
    }
    @Test void duplicateDoesNotWriteCountOrHeat() {
        post(8); when(views.insert(eq(42L), eq(7), any())).thenThrow(new DuplicateKeyException("duplicate"));
        when(views.currentViewCount(42L)).thenReturn(4);
        PostViewBO result = service.recordView(42L); assertFalse(result.isCounted()); assertEquals(4, result.getViewCnt());
        assertEquals("ALREADY_COUNTED", result.getReason()); verify(posts, never()).updateViewCntById(anyInt(), anyLong());
        verifyNoInteractions(events, hot);
    }
    @Test void missingPostDoesNotWriteFact() {
        assertThrows(CommonBizException.class, () -> service.recordView(42L)); verifyNoInteractions(views, events, hot);
    }
    @Test void missingFactDoesNotIncrement() {
        post(8); assertThrows(CommonBizException.class, () -> service.recordView(42L));
        verify(posts, never()).updateViewCntById(anyInt(), anyLong()); verifyNoInteractions(events, hot);
    }
    @Test void failedCounterDoesNotAppendHeat() {
        post(8); when(views.insert(eq(42L), eq(7), any())).thenReturn(1);
        assertThrows(CommonBizException.class, () -> service.recordView(42L)); verifyNoInteractions(events, hot);
    }
    @Test void failedEventDoesNotScheduleRedis() {
        post(8); when(views.insert(eq(42L), eq(7), any())).thenReturn(1); when(posts.updateViewCntById(1, 42L)).thenReturn(1);
        assertThrows(CommonBizException.class, () -> service.recordView(42L)); verifyNoInteractions(hot);
    }
    @Test void dateUsesShanghaiRatherThanServerTimezone() {
        assertEquals("2026-10-01", CommunityViewService.viewDay(Instant.parse("2026-10-01T15:59:59Z")).toString());
        assertEquals("2026-10-02", CommunityViewService.viewDay(Instant.parse("2026-10-01T16:00:00Z")).toString());
    }
    @Test void transactionRollsBackAllExceptions() throws Exception {
        Transactional annotation = CommunityViewService.class.getMethod("recordView", long.class).getAnnotation(Transactional.class);
        assertArrayEquals(new Class<?>[]{Exception.class}, annotation.rollbackFor());
    }
    @Test void validatesBoundedConfiguration() {
        CommunityViewProperties props = new CommunityViewProperties(); props.validate();
        assertEquals(5000, props.getDwellMillis(), "Default effective-view dwell is five seconds");
        props.setDwellMillis(499); assertThrows(IllegalStateException.class, props::validate);
        props.setDwellMillis(10001); assertThrows(IllegalStateException.class, props::validate);
        props.setDwellMillis(500); props.validate();
        props.setDwellMillis(10000); props.validate();
        props.setDwellMillis(5000); props.setPermitsPerWindow(0); assertThrows(IllegalStateException.class, props::validate);
        props.setPermitsPerWindow(60); props.setRateWindowSeconds(0); assertThrows(IllegalStateException.class, props::validate);
    }
}
