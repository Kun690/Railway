package com.life.bank.palm.service.snowflake;

import com.life.bank.palm.service.snowflake.config.SnowflakeIdWorker;

/**
 * 维护者：lkl
 * @date: 2024-04-15
 * @desc:
 */
public class SnowflakeIdUtils {
    private static SnowflakeIdWorker snowflakeIdWorker;

    public SnowflakeIdUtils() {
    }

    public static long nextId() {
        return snowflakeIdWorker.nextId();
    }

    public static void setSnowflakeIdWorker(SnowflakeIdWorker snowflakeIdWorker) {
        SnowflakeIdUtils.snowflakeIdWorker = snowflakeIdWorker;
    }
}
