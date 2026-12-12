package com.life.bank.palm.dao.community.mapper;

import com.life.bank.palm.dao.community.pojo.CommunityPostHeatEventPO;
import org.apache.ibatis.annotations.Param;

import java.util.Date;
import java.util.List;

public interface CommunityPostHeatEventMapper {

    int insert(CommunityPostHeatEventPO event);

    List<CommunityPostHeatEventPO> selectSince(@Param("rangeStart") Date rangeStart);
}
