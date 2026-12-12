package com.life.bank.palm.web.controller.trade.vo;

import io.swagger.annotations.ApiModel;
import io.swagger.annotations.ApiModelProperty;
import lombok.Data;

import java.util.List;
import java.util.Date;

/**
 * 维护者：lkl
 */
@Data
@ApiModel("全部对账数据看板")
public class TradeBoardCheckingVo {
    @ApiModelProperty("营收数据")
    private List<TradeBoardVO> revenueList;
    @ApiModelProperty("支出数据")
    private List<TradeBoardVO> payList;
    @ApiModelProperty("实际快照汇总时间")
    private Date refreshedAt;
    @ApiModelProperty("全部内部流水收入总额，精确小数字符串")
    private String totalIncome;
    @ApiModelProperty("全部内部流水支出总额，精确小数字符串")
    private String totalExpense;
}
