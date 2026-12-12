package com.life.bank.palm.service.community;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.community.mapper.CollectDataMapper;
import com.life.bank.palm.dao.community.mapper.CommentMapper;
import com.life.bank.palm.dao.community.mapper.CommunityPostHeatEventMapper;
import com.life.bank.palm.dao.community.mapper.CommunityPostMapper;
import com.life.bank.palm.dao.community.mapper.ReplyMapper;
import com.life.bank.palm.dao.community.mapper.ZanDataMapper;
import com.life.bank.palm.dao.community.mapper.CommunityFollowMapper;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.dao.community.pojo.CollectDataPO;
import com.life.bank.palm.dao.community.pojo.CommentPO;
import com.life.bank.palm.dao.community.pojo.CommunityPostHeatEventPO;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.dao.community.pojo.ReplyPO;
import com.life.bank.palm.dao.community.pojo.PostCommentCountPO;
import com.life.bank.palm.service.community.bo.PostInteractionBO;
import com.life.bank.palm.dao.user.mapper.UserMapper;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.community.enums.CommentTypeEnum;
import com.life.bank.palm.service.community.enums.HotPostEventTypeEnum;
import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import com.life.bank.palm.service.snowflake.config.SnowflakeIdWorker;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CommunityPostServiceTest {

    @Mock
    private CommunityPostMapper communityPostMapper;
    @Mock
    private ZanDataMapper zanDataMapper;
    @Mock
    private CollectDataMapper collectDataMapper;
    @Mock
    private CommentMapper commentMapper;
    @Mock
    private ReplyMapper replyMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private HotPostRankingService hotPostRankingService;
    @Mock
    private CommunityPostHeatEventMapper communityPostHeatEventMapper;
    @Mock
    private CommunityFollowMapper communityFollowMapper;
    @Mock private CommunityViewService communityViewService;

    private CommunityPostService service;

    @BeforeEach
    void setUp() {
        service = new CommunityPostService();
        ReflectionTestUtils.setField(service, "communityPostMapper", communityPostMapper);
        ReflectionTestUtils.setField(service, "zanDataMapper", zanDataMapper);
        ReflectionTestUtils.setField(service, "collectDataMapper", collectDataMapper);
        ReflectionTestUtils.setField(service, "commentDataMapper", commentMapper);
        ReflectionTestUtils.setField(service, "replyMapper", replyMapper);
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ReflectionTestUtils.setField(service, "hotPostRankingService", hotPostRankingService);
        ReflectionTestUtils.setField(service, "communityPostHeatEventMapper", communityPostHeatEventMapper);
        ReflectionTestUtils.setField(service, "communityFollowMapper", communityFollowMapper);
        ReflectionTestUtils.setField(service, "communityViewService", communityViewService);
        lenient().when(communityPostHeatEventMapper.insert(any(CommunityPostHeatEventPO.class)))
                .thenReturn(1);
        SnowflakeIdUtils.setSnowflakeIdWorker(new SnowflakeIdWorker(1, 1));
        UserPO currentUser = new UserPO();
        currentUser.setId(7);
        RequestContextUtil.initUser(currentUser);
    }

    @AfterEach
    void tearDown() {
        RequestContextUtil.clearContext();
    }

    @Test void shouldPublishAndBumpDurableCacheGeneration() {
        CommunityPostPO post = new CommunityPostPO();
        post.setViewCnt(999); post.setZanCnt(99); post.setCollectCnt(99);
        when(communityPostMapper.insertSelective(post)).thenReturn(1);
        when(communityFollowMapper.bumpAuthorRevision(7)).thenReturn(1);
        service.createOne(post);
        assertEquals(7, post.getUserId()); assertNotNull(post.getId());
        assertEquals(0, post.getViewCnt()); assertEquals(0, post.getZanCnt()); assertEquals(0, post.getCollectCnt());
        verify(communityFollowMapper).bumpAuthorRevision(7);
    }

    @Test void shouldFailPublicationWhenDurableIndexVersionIsNotWritten() {
        CommunityPostPO post = new CommunityPostPO();
        when(communityPostMapper.insertSelective(post)).thenReturn(1);
        assertThrows(CommonBizException.class, () -> service.createOne(post));
        verify(communityFollowMapper).bumpAuthorRevision(7);
    }

    @Test void failedPublicationMustNotAdvanceCacheGeneration() {
        CommunityPostPO post = new CommunityPostPO();
        assertThrows(CommonBizException.class, () -> service.createOne(post));
        verify(communityFollowMapper, never()).bumpAuthorRevision(anyInt());
    }

    @Test
    void shouldCreateReplyWithCorrectTargetFields() {
        CommentPO comment = new CommentPO();
        comment.setId(10);
        comment.setCommentUserId(8);
        when(commentMapper.selectOneById(10)).thenReturn(comment);
        when(replyMapper.insertSelective(any(ReplyPO.class))).thenAnswer(invocation -> {
            ReplyPO reply = invocation.getArgument(0);
            reply.setId(99);
            return 1;
        });

        Integer replyId = service.doReply(10, "hello", CommentTypeEnum.REPLY, null);

        ArgumentCaptor<ReplyPO> captor = ArgumentCaptor.forClass(ReplyPO.class);
        verify(replyMapper).insertSelective(captor.capture());
        ReplyPO inserted = captor.getValue();
        assertEquals(99, replyId);
        assertEquals(7, inserted.getReplierId());
        assertEquals(8, inserted.getRepliedUserId());
        assertNull(inserted.getRepliedId());
    }

    @Test
    void shouldRejectReplyToAnotherCommentsReply() {
        CommentPO comment = new CommentPO();
        comment.setId(10);
        comment.setCommentUserId(8);
        ReplyPO reply = new ReplyPO();
        reply.setId(20);
        reply.setCommentId(99);
        when(commentMapper.selectOneById(10)).thenReturn(comment);
        when(replyMapper.selectOneById(20)).thenReturn(reply);
        assertThrows(CommonBizException.class, () -> service.doReply(10, "hello", CommentTypeEnum.REPLY, 20));
        verify(replyMapper, never()).insertSelective(any());
    }

    @Test
    void shouldRejectDeletingAnotherUsersReply() {
        ReplyPO reply = new ReplyPO();
        reply.setId(20);
        reply.setReplierId(8);
        when(replyMapper.selectOneById(20)).thenReturn(reply);
        assertThrows(CommonBizException.class, () -> service.deleteReply(20));
        verify(replyMapper, never()).deleteOwnedReply(anyInt(), anyInt());
    }

    @Test
    void shouldNotDecreaseLikeCountWhenLikeDoesNotBelongToUser() {
        when(communityPostMapper.selectByPrimaryKey(42L)).thenReturn(new CommunityPostPO());
        when(zanDataMapper.deleteLikeInfo(anyInt(), anyLong(), anyInt())).thenReturn(0);

        assertThrows(CommonBizException.class, () -> service.unLikeOnePost(42L));

        verify(communityPostMapper, never()).updateZanCntById(anyInt(), anyLong());
        verify(communityPostHeatEventMapper, never()).insert(any(CommunityPostHeatEventPO.class));
        verify(hotPostRankingService, never())
                .recordLikeAfterCommit(anyLong(), anyBoolean(), any(Date.class));
    }

    @Test
    void shouldUpdateLikeHeatAfterFactAndCounterAreWritten() {
        when(communityPostMapper.selectByPrimaryKey(42L)).thenReturn(new CommunityPostPO());
        when(zanDataMapper.countLikeInfo(7, 42L, 1)).thenReturn(0);
        when(zanDataMapper.insertSelective(any())).thenReturn(1);
        when(communityPostMapper.updateZanCntById(1, 42L)).thenReturn(1);

        service.likeOnePost(42L);

        ArgumentCaptor<CommunityPostHeatEventPO> eventCaptor =
                ArgumentCaptor.forClass(CommunityPostHeatEventPO.class);
        verify(communityPostHeatEventMapper).insert(eventCaptor.capture());
        CommunityPostHeatEventPO event = eventCaptor.getValue();
        assertEquals(42L, event.getPostId());
        assertEquals(HotPostEventTypeEnum.LIKE.getCode(), event.getEventType());
        assertEquals(1, event.getEventDelta());
        assertNotNull(event.getId());
        assertNotNull(event.getOccurredAt());
        verify(hotPostRankingService).recordLikeAfterCommit(42L, true, event.getOccurredAt());
    }

    @Test
    void shouldPersistViewBeforeUpdatingHeat() {
        service.recordView(42L);
        verify(communityViewService).recordView(42L);
        verify(communityPostMapper, never()).updateViewCntById(anyInt(), anyLong());
    }

    @Test
    void shouldNotUpdateRedisWhenHeatEventCannotBePersisted() {
        org.mockito.Mockito.doThrow(new IllegalStateException("view transaction failed")).when(communityViewService).recordView(42L);
        assertThrows(IllegalStateException.class, () -> service.recordView(42L));
        verify(hotPostRankingService, never()).recordViewAfterCommit(anyLong(), any(Date.class));
    }

    @Test
    void shouldRejectDeletingAnotherUsersCollection() {
        when(communityPostMapper.selectByPrimaryKey(42L)).thenReturn(new CommunityPostPO());
        CollectDataPO collect = new CollectDataPO();
        collect.setId(5);
        collect.setCollectUserId(8);
        collect.setCollectEntityId(42L);
        when(collectDataMapper.selectOneById(5)).thenReturn(collect);

        assertThrows(CommonBizException.class, () -> service.unCollectOnePost(5, 42L));

        verify(collectDataMapper, never()).deleteOwnedCollect(anyInt(), anyInt(), anyLong(), anyInt());
        verify(communityPostMapper, never()).updateCollectCntById(anyInt(), anyLong());
    }

    @Test
    void shouldReturnBatchInteractionStateForCurrentUser() {
        List<Long> ids = Arrays.asList(42L, 43L);
        PostCommentCountPO count = new PostCommentCountPO();
        count.setPostId(42L);
        count.setCommentCount(3);
        CollectDataPO collect = new CollectDataPO();
        collect.setId(9);
        collect.setCollectEntityId(43L);
        when(commentMapper.countByPostIds(ids, 1)).thenReturn(Collections.singletonList(count));
        when(zanDataMapper.selectLikedPostIds(7, ids, 1)).thenReturn(Collections.singletonList(42L));
        when(collectDataMapper.selectByUserAndPostIds(7, ids, 1))
                .thenReturn(Collections.singletonList(collect));

        List<PostInteractionBO> states = service.getInteractionStates(ids);

        assertEquals("42", states.get(0).getPostId());
        assertEquals(true, states.get(0).isLiked());
        assertEquals(3, states.get(0).getCommentCount());
        assertNull(states.get(0).getCollectId());
        assertEquals("43", states.get(1).getPostId());
        assertEquals(false, states.get(1).isLiked());
        assertEquals(9, states.get(1).getCollectId());
        assertEquals(0, states.get(1).getCommentCount());
    }

    @Test
    void shouldNotReadPersonalReactionsForAnonymousVisitor() {
        RequestContextUtil.clearContext();
        List<Long> ids = Collections.singletonList(42L);
        when(commentMapper.countByPostIds(ids, 1)).thenReturn(Collections.emptyList());

        List<PostInteractionBO> states = service.getInteractionStates(ids);

        assertEquals(false, states.get(0).isLiked());
        assertEquals(0, states.get(0).getCommentCount());
        assertNull(states.get(0).getCollectId());
        verify(zanDataMapper, never()).selectLikedPostIds(anyInt(), any(), anyInt());
        verify(collectDataMapper, never()).selectByUserAndPostIds(anyInt(), any(), anyInt());
    }
}
