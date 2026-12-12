package com.life.bank.palm.service.community;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.community.mapper.CommunityFollowMapper;
import com.life.bank.palm.dao.user.mapper.UserMapper;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import com.life.bank.palm.service.community.config.CommunitySocialProperties;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.client.RedisException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@ExtendWith(MockitoExtension.class)
class CommunityFollowServiceTest {
    @Mock CommunityFollowMapper follows;
    @Mock UserMapper users;
    @Mock RedissonClient redis;
    CommunityFollowService service;
    @BeforeEach void init() { service = new CommunityFollowService(follows, users, redis, new CommunitySocialProperties()); RequestContextUtil.initUser(user(7)); }
    @AfterEach void clear() { RequestContextUtil.clearContext(); }
    @Test void rejectsAnonymousAndSelf() {
        assertThrows(CommonBizException.class, () -> service.setFollowing(7, true));
        RequestContextUtil.clearContext();
        assertThrows(CommonBizException.class, () -> service.setFollowing(8, true));
        verifyNoInteractions(follows, redis);
    }
    @Test void followIsOwnedAndSerializedByFollowerRow() {
        when(users.lockActiveUserId(7)).thenReturn(7); when(users.selectOneByIdAndIsDelete(8, 0)).thenReturn(user(8));
        when(follows.followingIds(7)).thenReturn(Collections.emptyList());
        assertTrue(service.setFollowing(8, true));
        org.mockito.InOrder order = inOrder(users, follows);
        order.verify(users).lockActiveUserId(7); order.verify(users).selectOneByIdAndIsDelete(8, 0);
        order.verify(follows).followingIds(7); order.verify(follows).countFollowing(7); order.verify(follows).follow(7, 8);
        verifyNoInteractions(redis);
    }
    @Test void duplicateFollowAtCapacityStillSucceeds() {
        when(users.lockActiveUserId(7)).thenReturn(7); when(users.selectOneByIdAndIsDelete(8, 0)).thenReturn(user(8));
        when(follows.followingIds(7)).thenReturn(Collections.singletonList(8));
        assertTrue(service.setFollowing(8, true)); verify(follows, never()).countFollowing(anyInt());
    }
    @Test void capsNewRelationsWithoutInserting() {
        when(users.lockActiveUserId(7)).thenReturn(7); when(users.selectOneByIdAndIsDelete(8, 0)).thenReturn(user(8));
        when(follows.countFollowing(7)).thenReturn(200);
        assertThrows(CommonBizException.class, () -> service.setFollowing(8, true)); verify(follows, never()).follow(anyInt(), anyInt());
    }
    @Test void doesNotFollowMissingUser() {
        when(users.lockActiveUserId(7)).thenReturn(7);
        assertThrows(CommonBizException.class, () -> service.setFollowing(8, true)); verifyNoInteractions(follows);
    }
    @Test void unfollowAlsoRemovesInactiveTargetAndIsIdempotent() {
        when(users.lockActiveUserId(7)).thenReturn(7);
        assertFalse(service.setFollowing(8, false)); assertFalse(service.setFollowing(8, false));
        verify(follows, times(2)).unfollow(7, 8); verify(users, never()).selectOneByIdAndIsDelete(anyInt(), anyInt());
    }
    @Test void statusesAreBoundedAndUseCurrentUser() {
        when(follows.followingIds(7)).thenReturn(Arrays.asList(8, 9));
        assertEquals(Boolean.TRUE, service.statuses(Arrays.asList(8, 10)).get(8));
        assertEquals(Boolean.FALSE, service.statuses(Arrays.asList(8, 10)).get(10));
        assertThrows(CommonBizException.class, () -> service.statuses(Collections.nCopies(51, 8)));
        assertThrows(CommonBizException.class, () -> service.statuses(Collections.singletonList(-1)));
    }
    @Test void commonFallsBackToDatabaseAndDoesNotExposeAccountFields() throws Exception {
        when(users.selectOneByIdAndIsDelete(8, 0)).thenReturn(user(8));
        when(follows.followingIds(7)).thenReturn(Arrays.asList(9, 10));
        when(follows.followingIds(8)).thenReturn(Arrays.asList(9, 11));
        when(redis.getScript(StringCodec.INSTANCE)).thenThrow(new RedisException("isolated Redis failure"));
        UserPO person = user(9); person.setNickname("共同关注用户"); person.setPhone("private-phone"); person.setPassword("private-password");
        person.setCardId("private-card"); person.setBalance("999");
        when(users.selectUsers(Collections.singletonList(9), 0)).thenReturn(Collections.singletonList(person));
        String json = new ObjectMapper().writeValueAsString(service.common(8, 1, 10));
        assertTrue(json.contains("共同关注用户")); assertFalse(json.contains("private-"));
        assertFalse(json.contains("balance")); assertFalse(json.contains("password")); assertFalse(json.contains("phone"));
    }
    @Test void relationsRejectInvalidPaginationBeforeDatabaseAccess() {
        assertThrows(CommonBizException.class, () -> service.relations(false, 0, 10));
        assertThrows(CommonBizException.class, () -> service.relations(true, 1, 51)); verifyNoInteractions(follows);
    }
    private static UserPO user(int id) { UserPO user = new UserPO(); user.setId(id); return user; }
}
