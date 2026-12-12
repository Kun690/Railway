package com.life.bank.palm.web.controller.benefit.vo;

import com.life.bank.palm.service.benefit.bo.BenefitActivityBO;
import io.swagger.annotations.ApiModel;
import io.swagger.annotations.ApiModelProperty;
import lombok.Data;

import java.util.Date;

@Data
@ApiModel("AI 权益活动详情")
public class BenefitActivityVO {

    @ApiModelProperty("活动 ID")
    private Long id;
    @ApiModelProperty("活动名称")
    private String activityName;
    @ApiModelProperty("开始时间")
    private Date beginTime;
    @ApiModelProperty("结束时间")
    private Date endTime;
    @ApiModelProperty("总库存")
    private Integer totalStock;
    @ApiModelProperty("展示库存")
    private Integer displayStock;
    @ApiModelProperty("单份 AI 配额")
    private Integer quotaAmount;
    @ApiModelProperty("NOT_STARTED、IN_PROGRESS、ENDED、DISABLED")
    private String activityStatus;

    public static BenefitActivityVO from(BenefitActivityBO activity) {
        BenefitActivityVO result = new BenefitActivityVO();
        result.setId(activity.getId());
        result.setActivityName(activity.getActivityName());
        result.setBeginTime(activity.getBeginTime());
        result.setEndTime(activity.getEndTime());
        result.setTotalStock(activity.getTotalStock());
        result.setDisplayStock(activity.getDisplayStock());
        result.setQuotaAmount(activity.getQuotaAmount());
        result.setActivityStatus(activity.getActivityStatus().name());
        return result;
    }
}
