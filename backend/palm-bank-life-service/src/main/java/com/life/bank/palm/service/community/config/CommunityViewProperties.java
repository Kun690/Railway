package com.life.bank.palm.service.community.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import javax.annotation.PostConstruct;

@Data
@Component
@ConfigurationProperties(prefix = "community.view")
public class CommunityViewProperties {
    private int dwellMillis = 5000;
    private int permitsPerWindow = 60;
    private int rateWindowSeconds = 60;

    @PostConstruct public void validate() {
        if (dwellMillis < 500 || dwellMillis > 10000 || permitsPerWindow < 1 || permitsPerWindow > 300
                || rateWindowSeconds < 1 || rateWindowSeconds > 3600) {
            throw new IllegalStateException("community.view 配置不合法：停留 500~10000 毫秒，频次 1~300，窗口 1~3600 秒");
        }
    }
}
