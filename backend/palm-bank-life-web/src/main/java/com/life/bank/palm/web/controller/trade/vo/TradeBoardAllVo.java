package com.life.bank.palm.web.controller.trade.vo;

import com.life.bank.palm.dao.trade.pojo.TradeBoardPO;
import io.swagger.annotations.ApiModel;
import io.swagger.annotations.ApiModelProperty;
import lombok.Data;

import java.util.List;
import java.util.Date;

/**
 * 维护者：lkl
 */
@Data
@ApiModel("看板数据全部内容")
public class TradeBoardAllVo {
    @ApiModelProperty("日数据")
    private List<TradeBoardVO> dateList;
    @ApiModelProperty("月数据")
    private List<TradeBoardVO> monthList;
    @ApiModelProperty("实际快照汇总时间")
    private Date refreshedAt;
}
