package com.life.bank.palm.dao.benefit.mapper;

import com.life.bank.palm.dao.benefit.pojo.AiBenefitActivityPO;
import org.apache.ibatis.annotations.Param;

import java.util.Date;
import java.util.List;

public interface AiBenefitActivityMapper {

    AiBenefitActivityPO selectById(@Param("id") Long id);

    int insertSelective(AiBenefitActivityPO activity);

    int updateByIdAndVersion(AiBenefitActivityPO activity);

    int decrementAvailableStock(@Param("id") Long id);

    List<AiBenefitActivityPO> selectWarmupCandidates(@Param("enabledStatus") Integer enabledStatus,
                                                      @Param("now") Date now,
                                                      @Param("warmupDeadline") Date warmupDeadline);
}
