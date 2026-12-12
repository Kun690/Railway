package com.life.bank.palm.dao.benefit.mapper;

import com.life.bank.palm.dao.benefit.pojo.AiBenefitClaimPO;
import org.apache.ibatis.annotations.Param;

public interface AiBenefitClaimMapper {

    AiBenefitClaimPO selectByEventId(@Param("eventId") String eventId);

    AiBenefitClaimPO selectByActivityAndUser(@Param("activityId") Long activityId,
                                             @Param("userId") Integer userId);

    int insertIgnore(AiBenefitClaimPO claim);

    int updateStatusByEventId(@Param("eventId") String eventId,
                              @Param("status") Integer status,
                              @Param("failReason") String failReason);
}
