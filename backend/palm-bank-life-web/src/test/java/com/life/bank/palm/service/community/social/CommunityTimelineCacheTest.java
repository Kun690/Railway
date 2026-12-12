package com.life.bank.palm.service.community.social;

import com.life.bank.palm.dao.community.mapper.CommunityPostMapper;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.service.community.config.CommunitySocialProperties;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.redisson.client.codec.StringCodec;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommunityTimelineCacheTest {
    @Test void redisFailureFallsBackToTheSameDatabaseKeysetBoundary() {
        RedissonClient redis = mock(RedissonClient.class); CommunityPostMapper posts = mock(CommunityPostMapper.class);
        FeedCursor cursor = new FeedCursor(); cursor.setSnapshotMaxId(999L); cursor.setBeforeTime(1767225600000L); cursor.setBeforeId(100L);
        CommunityPostPO row = new CommunityPostPO(); row.setId(99L);
        List<CommunityPostPO> expected = Collections.singletonList(row);
        when(redis.getScript(StringCodec.INSTANCE)).thenThrow(new RedisException("isolated Redis failure"));
        when(posts.authorTimeline(8, 999L, new Date(1767225600000L), 100L, 11)).thenReturn(expected);
        assertSame(expected, new CommunityTimelineCache(redis, posts, new CommunitySocialProperties()).page(8, 4, cursor, 11));
        verify(posts, never()).authorTimeline(8, null, null, null, 501);
    }
}
