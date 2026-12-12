package com.life.bank.palm.web.controller.comunity.vo;

import io.swagger.annotations.ApiModel;
import io.swagger.annotations.ApiModelProperty;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@ApiModel("社区热帖实体")
public class HotCommunityPostVO extends CommunityPostVo {

    @ApiModelProperty("当前榜单名次")
    private Integer rank;

    @ApiModelProperty("当前热度分")
    private Double heatScore;
}
