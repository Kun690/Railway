package com.life.bank.palm.web.controller.search;

import com.life.bank.palm.common.result.CommonResponse;
import com.life.bank.palm.common.result.PageResult;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.service.search.SearchAllService;
import com.life.bank.palm.service.search.enums.SearchTypeEnum;
import com.life.bank.palm.web.controller.comunity.vo.CommunityPostVo;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SearchControllerPostIdTest {

    @Test
    void shouldReturnSnowflakePostIdAsStringWithoutPrecisionLoss() {
        SearchAllService searchService = mock(SearchAllService.class);
        SearchController controller = new SearchController();
        ReflectionTestUtils.setField(controller, "searchAllService", searchService);
        CommunityPostPO post = new CommunityPostPO();
        post.setId(934178103448829952L);
        post.setTitle("测试帖子");
        Map<SearchTypeEnum, PageResult> results = new EnumMap<>(SearchTypeEnum.class);
        results.put(SearchTypeEnum.POST_SEARCH,
                PageResult.buildByResult(1, 1, 10, Collections.singletonList(post)));
        when(searchService.search("测试", 1, 10)).thenReturn(results);

        CommonResponse<Object> response = controller.searchAll(1, "测试", 1, 10);

        assertTrue(response.isSuccess());
        PageResult<?> page = (PageResult<?>) response.getData();
        CommunityPostVo returned = (CommunityPostVo) page.getResult().get(0);
        assertEquals("934178103448829952", returned.getId());
    }
}
