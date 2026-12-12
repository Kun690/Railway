package com.life.bank.palm.service.search;

import cn.hutool.core.util.PageUtil;
import com.life.bank.palm.common.result.PageResult;
import com.life.bank.palm.dao.community.mapper.CommunityPostMapper;
import com.life.bank.palm.dao.trade.mapper.TradeRecordMapper;
import com.life.bank.palm.dao.user.mapper.UserMapper;
import com.life.bank.palm.service.search.enums.SearchTypeEnum;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.HashMap;
import java.util.Map;
import com.life.bank.palm.dao.rail.RailReportMapper;
import com.life.bank.palm.dao.rail.RailCaseScope;
import com.life.bank.palm.common.exception.CommonBizException;
import org.springframework.transaction.annotation.Transactional;

/**
 * 维护者：lkl
 */
@Service
public class SearchAllService {
    @Resource
    private TradeRecordMapper recordMapper;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private CommunityPostMapper communityPostMapper;



    @Autowired
    private RailReportMapper rail;

    @Transactional(readOnly=true)
    public PageResult<?> railway(String category, String q, int page, int size) {
        RailCaseScope scope = RailCaseScope.current();
        if (scope == null || q == null || q.length()>100 || size<1 || size>50 || page<1)
            throw new CommonBizException("搜索范围或分页无效");
        long offset = (page-1L)*size;
        int actor=scope.getActor(), project=scope.getProject(), section=scope.getSection();
        switch (category) {
            case "people": return PageResult.buildByResult(rail.countPeople(actor,project,section,q),page,size,
                    rail.searchPeople(actor,project,section,q,offset,size));
            case "movements": return PageResult.buildByResult(rail.countMovements(actor,project,section,q),page,size,
                    rail.searchMovements(actor,project,section,q,offset,size));
            case "cases": return PageResult.buildByResult(communityPostMapper.searchCount(q),page,size,
                    communityPostMapper.search(q,offset,size).stream().map(post -> {
                        Map<String,Object> row = new HashMap<>();
                        row.put("id",String.valueOf(post.getId())); row.put("title",post.getTitle()); row.put("content",post.getContent());
                        return row;
                    }).collect(java.util.stream.Collectors.toList()));
            default: throw new CommonBizException("搜索分类无效");
        }
    }

    public Map<SearchTypeEnum, PageResult> search(String keywords, int pageNo, int pageSize) {
        Map<SearchTypeEnum, PageResult> ret = new HashMap<>();
        long offset = PageUtil.getStart(pageNo - 1, pageSize);
        int limit = pageSize;
        ret.put(SearchTypeEnum.POST_SEARCH,
                PageResult.buildByResult(communityPostMapper.searchCount(keywords),  pageNo, pageSize,communityPostMapper.search(keywords, offset, limit))
        );
        ret.put(SearchTypeEnum.USER_SEARCH,
                PageResult.buildByResult(userMapper.searchCount(keywords),  pageNo, pageSize,userMapper.search(keywords, offset, limit))
        );
        ret.put(SearchTypeEnum.TRADE_SEARCH,
                PageResult.buildByResult(
                        recordMapper.searchCount(RequestContextUtil.getCurrentUserId(), keywords),
                        pageNo,
                        pageSize,
                        recordMapper.search(RequestContextUtil.getCurrentUserId(), keywords, offset, limit))
        );
        return ret;
    }

}
