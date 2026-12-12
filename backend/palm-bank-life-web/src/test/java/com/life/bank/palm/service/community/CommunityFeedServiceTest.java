package com.life.bank.palm.service.community;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.community.mapper.*;
import com.life.bank.palm.dao.community.pojo.*;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.community.bo.FollowingFeedBO;
import com.life.bank.palm.service.community.config.CommunitySocialProperties;
import com.life.bank.palm.service.community.social.*;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.*;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@ExtendWith(MockitoExtension.class)
class CommunityFeedServiceTest {
    @Mock CommunityFollowMapper follows;
    @Mock CommunityPostMapper posts;
    @Mock CommunityTimelineCache timelines;
    CommunityFeedService service;
    List<CommunityPostPO> source;
    @BeforeEach void init() {
        UserPO user = new UserPO(); user.setId(7); RequestContextUtil.initUser(user);
        service = new CommunityFeedService(follows, posts, timelines, new CommunitySocialProperties()); source = new ArrayList<>();
    }
    @AfterEach void clear() { RequestContextUtil.clearContext(); }
    private void prepare() {
        when(follows.followingAuthors(7)).thenReturn(Arrays.asList(author(8), author(9)));
        when(posts.maxPostId()).thenAnswer(call -> source.stream().mapToLong(CommunityPostPO::getId).max().orElse(0L));
        when(timelines.page(anyInt(), anyLong(), any(FeedCursor.class), anyInt())).thenAnswer(call -> {
            int author = call.getArgument(0), limit = call.getArgument(3); FeedCursor cursor = call.getArgument(2);
            return source.stream().filter(p -> p.getUserId() == author && p.getId() <= cursor.getSnapshotMaxId())
                    .filter(p -> FeedCursor.member(p).compareTo(cursor.boundary()) < 0)
                    .sorted(Comparator.comparing((CommunityPostPO p) -> FeedCursor.member(p)).reversed()).limit(limit).collect(Collectors.toList());
        });
    }
    @Test void sameTimestampAcrossManyPagesHasNoDuplicatesOrOmissionsAndKeepsLongIdsExact() {
        for (int i = 0; i < 13; i++) source.add(post(9007199254740993L + i, i % 2 + 8, 1767225600000L));
        source.add(post(999999999999999999L, 10, 1767225601000L)); // Not followed.
        prepare(); Set<Long> seen = new LinkedHashSet<>(); String cursor = null;
        for (int page = 0; page < 10; page++) {
            FollowingFeedBO result = service.following(cursor, 2);
            for (CommunityPostPO post : result.getResult()) assertTrue(seen.add(post.getId()));
            if (!result.isHasMore()) break;
            assertNotEquals(cursor, result.getNextCursor()); cursor = result.getNextCursor();
        }
        assertEquals(13, seen.size()); assertEquals(9007199254741005L, seen.iterator().next().longValue());
        verify(timelines, never()).page(eq(10), anyLong(), any(), anyInt());
    }
    @Test void newPostBetweenPagesIsExcludedUntilRefreshAndDeletedPostDoesNotStopProgress() {
        for (long i = 1; i <= 6; i++) source.add(post(i, 8, 1767225600000L));
        prepare(); FollowingFeedBO first = service.following(null, 2);
        source.add(post(7, 8, 1767225600000L)); source.removeIf(p -> p.getId() == 4L);
        FollowingFeedBO next = service.following(first.getNextCursor(), 2);
        assertEquals(Arrays.asList(3L, 2L), next.getResult().stream().map(CommunityPostPO::getId).collect(Collectors.toList()));
        assertEquals(7L, service.following(null, 2).getResult().get(0).getId().longValue());
    }
    @Test void relationChangeRequiresRefreshRatherThanMixingTwoFeeds() {
        for (long i = 1; i <= 4; i++) source.add(post(i, 8, 1767225600000L)); prepare();
        String cursor = service.following(null, 2).getNextCursor();
        when(follows.followingAuthors(7)).thenReturn(Collections.singletonList(author(8)));
        assertEquals("关注关系已变化，请刷新关注动态", assertThrows(CommonBizException.class,
                () -> service.following(cursor, 2)).getMessage());
    }
    @Test void emptyFollowingHasNoTimelineOrMaxIdQueries() {
        when(follows.followingAuthors(7)).thenReturn(Collections.emptyList());
        FollowingFeedBO result = service.following(null, 10);
        assertTrue(result.getResult().isEmpty()); assertFalse(result.isHasMore()); assertNull(result.getNextCursor());
        verifyNoInteractions(posts, timelines);
    }
    @Test void invalidLimitAnonymousAndMalformedCursorAreRejected() {
        assertThrows(CommonBizException.class, () -> service.following(null, 21));
        when(follows.followingAuthors(7)).thenReturn(Collections.emptyList());
        assertThrows(CommonBizException.class, () -> service.following("not-a-cursor", 10));
        RequestContextUtil.clearContext(); assertThrows(CommonBizException.class, () -> service.following(null, 10));
    }
    @Test void cursorCannotBeReusedByAnotherAccount() {
        for (long i = 1; i <= 4; i++) source.add(post(i, 8, 1767225600000L)); prepare();
        String cursor = service.following(null, 2).getNextCursor();
        UserPO user = new UserPO(); user.setId(12); RequestContextUtil.initUser(user);
        when(follows.followingAuthors(12)).thenReturn(Arrays.asList(author(8), author(9)));
        assertThrows(CommonBizException.class, () -> service.following(cursor, 2));
    }
    private static FollowAuthorPO author(int id) { FollowAuthorPO author = new FollowAuthorPO(); author.setUserId(id); author.setRevision(0L); return author; }
    static CommunityPostPO post(long id, int author, long time) {
        CommunityPostPO post = new CommunityPostPO(); post.setId(id); post.setUserId(author); post.setCreateTime(new Date(time)); return post;
    }
}
