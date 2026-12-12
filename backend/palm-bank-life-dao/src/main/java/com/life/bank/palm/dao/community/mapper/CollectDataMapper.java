package com.life.bank.palm.dao.community.mapper;
import java.util.List;
import org.apache.ibatis.annotations.Param;

import com.life.bank.palm.dao.community.pojo.CollectDataPO;

/**
* 维护者：lkl
* @description 针对表【collect_data】的数据库操作Mapper
* @createDate 2024-09-04 22:47:42
* @Entity com.life.bank.palm.dao.community.pojo.CollectDataPO
*/
public interface CollectDataMapper {


    int insertSelective(CollectDataPO collectDataPO);

    List<CollectDataPO> checkHasCollect(@Param("collectUserId") Integer collectUserId,
                                        @Param("collectEntityId") Long collectEntityId,
                                        @Param("collectEntityType") Integer collectEntityType);

    List<CollectDataPO> selectByUserAndPostIds(@Param("collectUserId") Integer collectUserId,
                                               @Param("postIds") List<Long> postIds,
                                               @Param("collectEntityType") Integer collectEntityType);

    CollectDataPO selectOneById(@Param("id") Integer id);


    int deleteById(@Param("id") Integer id);

    int deleteOwnedCollect(@Param("id") Integer id,
                           @Param("collectUserId") Integer collectUserId,
                           @Param("collectEntityId") Long collectEntityId,
                           @Param("collectEntityType") Integer collectEntityType);

    List<CollectDataPO> selectByCollectUserId(@Param("collectUserId") Integer collectUserId);


}
