package com.life.bank.palm.service.benefit.cache;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class BenefitActivityMeta implements Serializable {

    private Long activityId;
    private Integer status;
    private Long beginTimeMillis;
    private Long endTimeMillis;

    private static final long serialVersionUID = 1L;
}
