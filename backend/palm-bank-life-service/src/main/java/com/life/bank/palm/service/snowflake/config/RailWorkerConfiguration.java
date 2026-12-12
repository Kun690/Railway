package com.life.bank.palm.service.snowflake.config;

import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Configuration
@Profile("railway")
public class RailWorkerConfiguration {
    private static final long LEASE_SECONDS = 60;
    private final RedissonClient redis;
    private final String owner = UUID.randomUUID().toString();
    private volatile String key;


    public RailWorkerConfiguration(RedissonClient redis) {
        this.redis = redis;
    }

    @Bean
    public SnowflakeIdWorker railwayWorker() {
        for (int slot = 0; slot < 64; slot++) {
            String candidate = "rail:snowflake:1:worker:" + slot;
            if (claim(candidate)) {
                key = candidate;
                SnowflakeIdWorker worker = new SnowflakeIdWorker(slot, 1) {
                    { tilNextMillis(timeGen()); }
                    @Override
                    public synchronized long nextId() {
                        long id = super.nextId();
                        if (renewOwnership()) return id;
                        // A restarted Redis may have lost the key. Reclaim only an empty slot.
                        if (claim(key)) {
                            tilNextMillis(timeGen());
                            id = super.nextId();
                            if (renewOwnership()) return id;
                        }
                        throw new IllegalStateException("铁路发号机器租约已失效");
                    }
                };
                SnowflakeIdUtils.setSnowflakeIdWorker(worker);
                return worker;
            }
        }
        throw new IllegalStateException("铁路发号机器号已全部占用");
    }

    private boolean claim(String candidate) {
        return redis.getBucket(candidate, StringCodec.INSTANCE).trySet(owner, LEASE_SECONDS, TimeUnit.SECONDS);
    }

    private boolean renewOwnership() {
        Long renewed = redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_WRITE,
                "if redis.call('get',KEYS[1]) == ARGV[1] then return redis.call('expire',KEYS[1],ARGV[2]) end return 0",
                RScript.ReturnType.INTEGER, Collections.singletonList(key), owner, String.valueOf(LEASE_SECONDS));
        return renewed == 1L;
    }

    // Keep an idle node registered. On shutdown the slot becomes available after its TTL.
    @Scheduled(fixedDelay = 10000)
    public void renew() {
        if (key != null) renewOwnership();
    }
}
