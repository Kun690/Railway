package com.life.bank.palm.service.community.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import javax.annotation.PostConstruct;
import java.util.concurrent.ThreadLocalRandom;

/** Bounded demo capacity; raising the hard ceilings requires separate capacity testing. */
@Data
@Component
@ConfigurationProperties(prefix = "community.social")
public class CommunitySocialProperties {
    private int maxFollowing = 200;
    private int timelineCapacity = 500;
    private int timelineTtlSeconds = 120;
    private int followingSetTtlSeconds = 300;

    @PostConstruct
    public void validate() {
        if (maxFollowing < 1 || maxFollowing > 200 || timelineCapacity < 20 || timelineCapacity > 2000
                || timelineTtlSeconds < 1 || timelineTtlSeconds > 3600
                || followingSetTtlSeconds < 1 || followingSetTtlSeconds > 3600) {
            throw new IllegalStateException("community.social 配置不合法：关注上限 1~200，索引容量 20~2000，TTL 1~3600 秒");
        }
    }

    public int timelineTtlWithJitter() { return jitter(timelineTtlSeconds); }
    public int followingSetTtlWithJitter() { return jitter(followingSetTtlSeconds); }
    private int jitter(int seconds) { return seconds + ThreadLocalRandom.current().nextInt(seconds / 5 + 1); }
}
