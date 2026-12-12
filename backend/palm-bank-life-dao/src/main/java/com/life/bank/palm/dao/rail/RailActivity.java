package com.life.bank.palm.dao.rail;

import lombok.Data;
import java.util.Date;

@Data
public class RailActivity {
    private Long id;
    private int project;
    private int section;
    private String kind;
    private String activityName;
    private String eligibleRole;
    private Integer capacity;
    private Integer version;
    private Integer status;
    private Integer quotaAmount;
    private Date beginTime;
    private Date endTime;
    private Date expireTime;
}
