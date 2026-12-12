package com.life.bank.palm.dao.benefit.pojo;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * AI 权益活动数据库实体。
 */
@Data
public class AiBenefitActivityPO implements Serializable {

    private Long id;
    private String activityName;
    /** 0 草稿、1 启用、2 停用。 */
    private Integer status;
    private Integer totalStock;
    private Integer availableStock;
    private Integer quotaAmount;
    private Date beginTime;
    private Date endTime;
    private Integer version;
    private Date createTime;
    private Date updateTime;

    private static final long serialVersionUID = 1L;
}
