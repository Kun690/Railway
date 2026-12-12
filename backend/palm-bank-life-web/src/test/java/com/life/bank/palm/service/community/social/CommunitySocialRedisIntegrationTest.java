package com.life.bank.palm.service.community.social;

import com.life.bank.palm.dao.community.mapper.CommunityFollowMapper;
import com.life.bank.palm.dao.community.mapper.CommunityPostMapper;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.dao.user.mapper.UserMapper;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.community.CommunityFollowService;
import com.life.bank.palm.service.community.config.CommunitySocialProperties;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.junit.jupiter.api.*;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.config.Config;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Real Redis commands, mocked database. Use an isolated Redis instance and -Dit.social.redis.address. */
class CommunitySocialRedisIntegrationTest {
    static RedissonClient redis;
    CommunityPostMapper mapper;
    CommunityTimelineCache cache;
    List<CommunityPostPO> source;
    final Set<String> ownedKeys = new HashSet<>();
    int authorId;
    @BeforeAll static void connect() {
        String address = System.getProperty("it.social.redis.address"); assumeTrue(address != null && !address.isEmpty());
        Config config = new Config(); config.useSingleServer().setAddress(address).setDatabase(15);
        redis = Redisson.create(config);
    }
    @AfterAll static void close() { if (redis != null) redis.shutdown(); }
    @BeforeEach void setup() {
        authorId = 100000000 + new Random().nextInt(100000000);
        mapper = mock(CommunityPostMapper.class); cache = new CommunityTimelineCache(redis, mapper, new CommunitySocialProperties()); source = new ArrayList<>();
        when(mapper.authorTimeline(eq(authorId), any(), any(), any(), anyInt())).thenAnswer(call -> {
            Long maxId = call.getArgument(1); Date before = call.getArgument(2); Long beforeId = call.getArgument(3);
            int limit = call.getArgument(4);
            return source.stream().filter(p -> p.getUserId() == authorId).filter(p -> maxId == null || p.getId() <= maxId)
                    .filter(p -> before == null || p.getCreateTime().before(before)
                            || p.getCreateTime().equals(before) && p.getId() < beforeId)
                    .sorted(Comparator.comparing((CommunityPostPO p) -> FeedCursor.member(p)).reversed())
                    .limit(limit).collect(Collectors.toList());
        });
        lenient().when(mapper.selectByIdIn(anyCollection())).thenAnswer(call -> {
            Collection<Long> ids = call.getArgument(0); return source.stream().filter(p -> ids.contains(p.getId())).collect(Collectors.toList());
        });
    }
    @AfterEach void cleanup() {
        if (!ownedKeys.isEmpty()) redis.getKeys().delete(ownedKeys.toArray(new String[0])); RequestContextUtil.clearContext();
    }
    private FeedCursor cursor() {
        FeedCursor cursor = new FeedCursor(); cursor.setSnapshotMaxId(Long.MAX_VALUE);
        cursor.setBeforeTime(1767225601000L); cursor.setBeforeId(Long.MAX_VALUE); return cursor;
    }
    private List<CommunityPostPO> page(long revision, FeedCursor cursor, int limit) {
        String key = SocialKeys.timeline(authorId, revision); ownedKeys.add(key); ownedKeys.add(key + ":meta");
        return cache.page(authorId, revision, cursor, limit);
    }
    private CommunityPostPO post(long id) {
        CommunityPostPO post = new CommunityPostPO(); post.setId(id); post.setUserId(authorId);
        post.setCreateTime(new Date(1767225600000L)); return post;
    }
    @Test void realLexCursorHandlesMoreThanOnePageOfIdenticalTimestampsWithoutLongPrecisionLoss() {
        for (int i = 0; i < 65; i++) source.add(post(9007199254740993L + i));
        FeedCursor cursor = cursor(); Set<Long> seen = new HashSet<>();
        while (true) {
            List<CommunityPostPO> rows = page(0, cursor, 7); if (rows.isEmpty()) break;
            rows.forEach(row -> assertTrue(seen.add(row.getId()))); cursor.advance(rows.get(rows.size() - 1));
        }
        assertEquals(65, seen.size()); verify(mapper, times(1)).authorTimeline(authorId, null, null, null, 501);
    }
    @Test void olderHistoryBeyondCacheCapacityStillLoads() {
        for (int i = 1; i <= 530; i++) source.add(post(i));
        FeedCursor cursor = cursor(); page(0, cursor, 10); cursor.advance(post(30));
        List<CommunityPostPO> older = page(0, cursor, 10);
        assertEquals(29L, older.get(0).getId().longValue());
        verify(mapper).authorTimeline(authorId, Long.MAX_VALUE, new Date(1767225600000L), 30L, 10);
    }
    @Test void deletionAndCorruptAuthorMemberRefillFromDatabase() {
        for (long i = 1; i <= 5; i++) source.add(post(i));
        FeedCursor cursor = cursor(); page(0, cursor, 3); source.removeIf(post -> post.getId() == 5L);
        assertEquals(Arrays.asList(4L, 3L, 2L), page(0, cursor, 3).stream().map(CommunityPostPO::getId).collect(Collectors.toList()));
        source.get(0).setUserId(authorId + 1);
        // The SQL fallback is the authority; a cache read must validate ownership before returning bodies.
        cursor.advance(post(2)); assertTrue(page(0, cursor, 1).isEmpty());
        verify(mapper, atLeastOnce()).authorTimeline(eq(authorId), eq(Long.MAX_VALUE), any(Date.class), anyLong(), anyInt());
    }
    @Test void versionedCacheRebuildSeesNewPostAndOldCursorExcludesIt() {
        for (long i = 1; i <= 4; i++) source.add(post(i));
        FeedCursor cursor = cursor(); cursor.setSnapshotMaxId(4L); page(0, cursor, 2);
        source.add(post(5)); cursor.advance(post(3));
        assertEquals(Arrays.asList(2L, 1L), page(1, cursor, 2).stream().map(CommunityPostPO::getId).collect(Collectors.toList()));
        assertEquals(5L, page(1, cursor(), 2).get(0).getId().longValue());
    }
    @Test void emptyCacheAndExpirationRebuildWithoutKeysFlush() {
        FeedCursor cursor = cursor(); assertTrue(page(0, cursor, 2).isEmpty()); assertTrue(page(0, cursor, 2).isEmpty());
        String key = SocialKeys.timeline(authorId, 0); redis.getKeys().delete(key, key + ":meta");
        source.add(post(1)); assertEquals(1, page(0, cursor, 2).size());
        assertTrue(redis.getBucket(key + ":meta").remainTimeToLive() > 0);
    }
    @Test void lostIndexOrIndividualMemberCannotPretendTheDatabaseTimelineIsEmpty() {
        for (long i = 1; i <= 5; i++) source.add(post(i));
        FeedCursor cursor = cursor(); page(0, cursor, 3);
        String key = SocialKeys.timeline(authorId, 0);
        redis.getKeys().delete(key); // Leave metadata: independent key eviction must trigger rebuild.
        assertEquals(5L, page(0, cursor, 3).get(0).getId().longValue());
        redis.<String>getScoredSortedSet(key, StringCodec.INSTANCE).remove(FeedCursor.member(post(5)));
        assertEquals(5L, page(0, cursor, 3).get(0).getId().longValue());
        verify(mapper, times(3)).authorTimeline(authorId, null, null, null, 501);
    }
    @Test void realSetIntersectionUsesImmutableRelationshipVersionsAndHandlesEmptySets() {
        CommunityFollowMapper follows = mock(CommunityFollowMapper.class); UserMapper users = mock(UserMapper.class);
        int me = authorId, other = authorId + 1; UserPO current = new UserPO(); current.setId(me); RequestContextUtil.initUser(current);
        when(users.selectOneByIdAndIsDelete(other, 0)).thenReturn(current);
        List<Integer> mine = Arrays.asList(8, 9), theirs = Arrays.asList(9, 10);
        when(follows.followingIds(me)).thenReturn(mine); when(follows.followingIds(other)).thenReturn(theirs);
        UserPO shared = new UserPO(); shared.setId(9);
        when(users.selectUsers(Collections.singletonList(9), 0)).thenReturn(Collections.singletonList(shared));
        ownedKeys.add(SocialKeys.follows(me, mine)); ownedKeys.add(SocialKeys.follows(other, theirs));
        CommunityFollowService service = new CommunityFollowService(follows, users, redis, new CommunitySocialProperties());
        assertEquals(9, service.common(other, 1, 10).getResult().get(0).getId());
        when(follows.followingIds(me)).thenReturn(Collections.emptyList()); ownedKeys.add(SocialKeys.follows(me, Collections.emptyList()));
        assertEquals(0, service.common(other, 1, 10).getTotalSize());
        assertTrue(redis.<String>getSet(SocialKeys.follows(me, Collections.emptyList()), StringCodec.INSTANCE).contains("0"));
    }
}
