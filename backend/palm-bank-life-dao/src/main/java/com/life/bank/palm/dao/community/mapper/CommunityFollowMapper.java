package com.life.bank.palm.dao.community.mapper;

import com.life.bank.palm.dao.community.pojo.FollowAuthorPO;
import org.apache.ibatis.annotations.Param;
import java.util.List;

public interface CommunityFollowMapper {
    boolean eligible(@Param("project") int project, @Param("userId") int userId);
    int follow(@Param("followerId") Integer followerId, @Param("followedId") Integer followedId);
    int unfollow(@Param("followerId") Integer followerId, @Param("followedId") Integer followedId);
    int countFollowing(@Param("userId") Integer userId);
    List<Integer> followingIds(@Param("userId") Integer userId);
    List<Integer> relationPage(@Param("userId") Integer userId, @Param("followers") boolean followers,
                               @Param("offset") int offset, @Param("limit") int limit);
    int relationCount(@Param("userId") Integer userId, @Param("followers") boolean followers);
    List<FollowAuthorPO> followingAuthors(@Param("userId") Integer userId);
    int bumpAuthorRevision(@Param("userId") Integer userId);
}
