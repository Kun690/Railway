package com.life.bank.palm.web.controller.user.vo;

import io.swagger.annotations.ApiModel;
import io.swagger.annotations.ApiModelProperty;
import lombok.Data;

/**
 * 维护者：lkl
 * @description ：登录/注册入参实体
 * @date ：2024/04/05 23:24
 */
@Data
@ApiModel("登录注册入参实体")
public class LoginReqVO {
    @ApiModelProperty("手机号")
    private String phone;
    @ApiModelProperty("密码")
    private String password;
}
