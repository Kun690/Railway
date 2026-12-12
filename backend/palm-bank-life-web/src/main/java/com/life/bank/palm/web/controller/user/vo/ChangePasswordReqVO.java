package com.life.bank.palm.web.controller.user.vo;

import io.swagger.annotations.ApiModel;
import io.swagger.annotations.ApiModelProperty;
import lombok.Data;

@Data
@ApiModel("已登录用户修改密码入参实体")
public class ChangePasswordReqVO {
    @ApiModelProperty("当前密码")
    private String currentPassword;

    @ApiModelProperty("新密码")
    private String newPassword;
}
