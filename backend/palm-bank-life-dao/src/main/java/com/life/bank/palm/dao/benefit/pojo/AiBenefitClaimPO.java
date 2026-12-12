package com.life.bank.palm.dao.benefit.pojo;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/** AI 权益领取事件持久化记录。 */
@Data
public class AiBenefitClaimPO implements Serializable {

    private Long id;
    private String eventId;
    private Long activityId;
    private Integer userId;
    private Integer quotaAmount;
    /** 0 处理中、1 成功、2 失败。 */
    private Integer status;
    private String requestId;
    private Date occurredAt;
    private String failReason;
    private Date createTime;
    private Date updateTime;

    private static final long serialVersionUID = 1L;
}
