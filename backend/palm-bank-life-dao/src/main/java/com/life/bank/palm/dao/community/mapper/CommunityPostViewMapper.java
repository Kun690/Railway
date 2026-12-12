package com.life.bank.palm.dao.community.mapper;

import org.apache.ibatis.annotations.Param;

public interface CommunityPostViewMapper {
    int insert(@Param("postId") long postId, @Param("viewerId") int viewerId, @Param("viewDay") String viewDay);
    /** Current read, including increments committed by another concurrent viewer. */
    Integer currentViewCount(@Param("postId") long postId);
}
