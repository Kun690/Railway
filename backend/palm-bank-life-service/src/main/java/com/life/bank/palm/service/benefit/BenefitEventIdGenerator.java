package com.life.bank.palm.service.benefit;

import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import org.springframework.stereotype.Component;

@Component
public class BenefitEventIdGenerator {

    public String nextEventId() {
        return String.valueOf(SnowflakeIdUtils.nextId());
    }
}
