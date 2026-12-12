package com.life.bank.palm.dao.community.mapper;
import java.util.List;
import org.apache.ibatis.annotations.Param;

import com.life.bank.palm.dao.community.pojo.CommentPO;
import com.life.bank.palm.dao.community.pojo.PostCommentCountPO;

/**
* 维护者：lkl
* @description 针对表【comment】的数据库操作Mapper
* @createDate 2024-05-05 15:25:01
* @Entity com.life.bank.palm.dao.community.pojo.CommentPO
*/
public interface CommentMapper {


    int insertSelective(CommentPO commentPO);


    CommentPO selectOneById(@Param("id") Integer id);

    int deleteById(@Param("id") Integer id);

    int deleteOwnedComment(@Param("id") Integer id,
                           @Param("commentUserId") Integer commentUserId);


    List<CommentPO> pageSearchComment(@Param("commentEntityId") Long commentEntityId,
                                      @Param("commentEntityType") Integer commentEntityType);

    List<PostCommentCountPO> countByPostIds(@Param("postIds") List<Long> postIds,
                                             @Param("commentEntityType") Integer commentEntityType);


}
