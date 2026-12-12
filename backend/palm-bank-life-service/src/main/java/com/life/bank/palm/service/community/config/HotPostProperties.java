package com.life.bank.palm.service.community.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;

@Data
@Component
@ConfigurationProperties(prefix = "community.hot")
public class HotPostProperties {

    private double viewScore = 0.1D;
    private double likeScore = 3D;
    private double collectScore = 5D;
    private double commentScore = 4D;
    private int dailyRetentionDays = 8;
    private int weeklyRetentionDays = 35;
    private int defaultLimit = 10;
    private int maxLimit = 50;
    private int rebuildLimit = 1000;

    @PostConstruct
    public void validate() {
        if (viewScore <= 0D || likeScore <= 0D || collectScore <= 0D || commentScore <= 0D
                || dailyRetentionDays <= 0 || weeklyRetentionDays <= 0
                || defaultLimit <= 0 || maxLimit < defaultLimit || rebuildLimit <= 0) {
            throw new IllegalStateException("community.hot 配置必须为合法正数");
        }
    }
}
