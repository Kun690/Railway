package com.life.bank.palm.web.controller.search;

import com.life.bank.palm.common.result.CommonResponse;
import com.life.bank.palm.common.result.PageResult;
import com.life.bank.palm.common.utils.EnumCache;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.service.search.SearchAllService;
import com.life.bank.palm.service.search.enums.SearchTypeEnum;
import com.life.bank.palm.web.anotations.LoginRequired;
import com.life.bank.palm.web.controller.user.convertor.UserVOConvertor;
import com.life.bank.palm.web.controller.user.vo.UserVO;
import com.life.bank.palm.web.controller.comunity.convertor.CommunityPostVoConvertor;
import com.life.bank.palm.web.controller.comunity.vo.CommunityPostVo;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import io.swagger.annotations.ApiParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 维护者：lkl
 */
@RestController
@RequestMapping("search")
@Api(tags = "全部的搜索接口")
public class SearchController {
    @Autowired
    private SearchAllService searchAllService;

    @GetMapping("keywords/search-all")
    @ApiOperation("全部搜索接口")
    @LoginRequired
    public CommonResponse<Object> searchAll(
            @RequestParam(defaultValue = "1") @ApiParam("搜索类型") Integer searchCode,
            @RequestParam(value = "keywords") @ApiParam("搜索关键字") String keywords,
            @RequestParam(defaultValue = "1") @ApiParam("页码") Integer pageNo,
            @RequestParam(defaultValue = "10") @ApiParam("每页数") Integer pageSize) {
        Map<SearchTypeEnum, PageResult> searchMap = searchAllService.search(keywords, pageNo, pageSize);
        SearchTypeEnum searchTypeEnum = EnumCache.findByValue(SearchTypeEnum.class, searchCode, SearchTypeEnum.POST_SEARCH);
        Object ret = searchMap.get(searchTypeEnum);
        if (searchTypeEnum == SearchTypeEnum.USER_SEARCH) {
            @SuppressWarnings("unchecked")
            PageResult<UserPO> userPage = (PageResult<UserPO>) ret;
            List<UserVO> users = UserVOConvertor.INSTANCE.toVOS(userPage.getResult());
            users.forEach(user -> {
                user.setPhone(null);
                user.setEmail(null);
                user.setCardId(null);
                user.setBalance(null);
            });
            ret = new PageResult<>(userPage.getTotalSize(), userPage.getPageSize(),
                    userPage.getPageNumber(), users);
        } else if (searchTypeEnum == SearchTypeEnum.POST_SEARCH) {
            @SuppressWarnings("unchecked")
            PageResult<CommunityPostPO> postPage = (PageResult<CommunityPostPO>) ret;
            List<CommunityPostVo> posts = CommunityPostVoConvertor.INSTANCE.toRecords(postPage.getResult());
            ret = new PageResult<>(postPage.getTotalSize(), postPage.getPageSize(),
                    postPage.getPageNumber(), posts);
        }
        return CommonResponse.buildSuccess(ret);
    }

}
