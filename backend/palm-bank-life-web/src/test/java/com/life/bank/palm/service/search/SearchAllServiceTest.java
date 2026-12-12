package com.life.bank.palm.service.search;

import com.life.bank.palm.common.result.PageResult;
import com.life.bank.palm.dao.community.mapper.CommunityPostMapper;
import com.life.bank.palm.dao.trade.mapper.TradeRecordMapper;
import com.life.bank.palm.dao.user.mapper.UserMapper;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.search.enums.SearchTypeEnum;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SearchAllServiceTest {

    @Mock
    private TradeRecordMapper recordMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private CommunityPostMapper communityPostMapper;

    @AfterEach
    void tearDown() {
        RequestContextUtil.clearContext();
    }

    @Test
    void shouldScopeTradeSearchToCurrentUserAndKeepPaginationOrder() {
        SearchAllService service = new SearchAllService();
        ReflectionTestUtils.setField(service, "recordMapper", recordMapper);
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ReflectionTestUtils.setField(service, "communityPostMapper", communityPostMapper);
        UserPO currentUser = new UserPO();
        currentUser.setId(7);
        RequestContextUtil.initUser(currentUser);
        when(recordMapper.searchCount(7, "coffee")).thenReturn(21);
        when(recordMapper.search(7, "coffee", 10L, 10)).thenReturn(Collections.emptyList());

        Map<SearchTypeEnum, PageResult> result = service.search("coffee", 2, 10);

        verify(recordMapper).searchCount(7, "coffee");
        verify(recordMapper).search(7, "coffee", 10L, 10);
        PageResult tradePage = result.get(SearchTypeEnum.TRADE_SEARCH);
        assertEquals(2, tradePage.getPageNumber());
        assertEquals(10, tradePage.getPageSize());
        assertEquals(21, tradePage.getTotalSize());
    }
}
