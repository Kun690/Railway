package com.life.bank.palm.service.benefit.bo;

import com.life.bank.palm.dao.benefit.pojo.AiBenefitActivityPO;
import com.life.bank.palm.service.benefit.enums.BenefitActivityStatusEnum;
import lombok.Data;

import java.util.Date;

@Data
public class BenefitActivityBO {

    private Long id;
    private String activityName;
    private Date beginTime;
    private Date endTime;
    private Integer totalStock;
    private Integer displayStock;
    private Integer quotaAmount;
    private BenefitActivityStatusEnum activityStatus;

    public static BenefitActivityBO from(AiBenefitActivityPO activity, Integer displayStock, Date now) {
        BenefitActivityBO result = new BenefitActivityBO();
        result.setId(activity.getId());
        result.setActivityName(activity.getActivityName());
        result.setBeginTime(activity.getBeginTime());
        result.setEndTime(activity.getEndTime());
        result.setTotalStock(activity.getTotalStock());
        result.setDisplayStock(displayStock);
        result.setQuotaAmount(activity.getQuotaAmount());
        result.setActivityStatus(resolveStatus(activity, now));
        return result;
    }

    private static BenefitActivityStatusEnum resolveStatus(AiBenefitActivityPO activity, Date now) {
        if (!Integer.valueOf(1).equals(activity.getStatus())) {
            return BenefitActivityStatusEnum.DISABLED;
        }
        if (now.before(activity.getBeginTime())) {
            return BenefitActivityStatusEnum.NOT_STARTED;
        }
        if (!now.before(activity.getEndTime())) {
            return BenefitActivityStatusEnum.ENDED;
        }
        return BenefitActivityStatusEnum.IN_PROGRESS;
    }
}
