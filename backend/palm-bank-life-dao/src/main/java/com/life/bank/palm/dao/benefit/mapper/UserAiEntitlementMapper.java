package com.life.bank.palm.dao.benefit.mapper;

import com.life.bank.palm.dao.benefit.pojo.UserAiEntitlementPO;
import org.apache.ibatis.annotations.Param;

import java.util.Date;
import java.util.List;

public interface UserAiEntitlementMapper {

    int insertIgnore(UserAiEntitlementPO entitlement);

    UserAiEntitlementPO selectNextConsumable(@Param("userId") Integer userId,
                                             @Param("now") Date now);

    UserAiEntitlementPO nextInProject(@Param("userId") int userId, @Param("project") int project, @Param("now") Date now);
    List<UserAiEntitlementPO> inProject(@Param("userId") int userId, @Param("project") int project);

    int consumeOne(@Param("id") Long id, @Param("now") Date now);

    List<UserAiEntitlementPO> selectByUserId(@Param("userId") Integer userId);
}
