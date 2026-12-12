package com.life.bank.palm.service.community;

import com.life.bank.palm.dao.rail.RailCaseScope;
import com.life.bank.palm.service.community.config.CommunityViewProperties;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Component;
import java.util.Collections;

/** One expiring counter per authenticated user; no client supplied identity or IP logging. */
@Slf4j
@Component
public class CommunityViewGate {
    static final String ACQUIRE = "local n=tonumber(redis.call('GET',KEYS[1]) or '0'); "
            + "if n >= tonumber(ARGV[1]) then return 0 end; "
            + "n=redis.call('INCR',KEYS[1]); "
            + "if n==1 or redis.call('PTTL',KEYS[1]) < 0 then redis.call('PEXPIRE',KEYS[1],ARGV[2]) end; return 1";
    private final RedissonClient redis;
    private final CommunityViewProperties properties;
    public CommunityViewGate(RedissonClient redis, CommunityViewProperties properties) {
        this.redis = redis; this.properties = properties;
    }
    public static String key(int userId) { return RailCaseScope.projectPrefix() + "community:view:rate:{" + userId + "}"; }
    public String acquire(int userId) {
        try {
            Number accepted = redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_WRITE,
                    ACQUIRE, RScript.ReturnType.INTEGER, Collections.<Object>singletonList(key(userId)),
                    String.valueOf(properties.getPermitsPerWindow()), String.valueOf(properties.getRateWindowSeconds() * 1000L));
            return accepted != null && accepted.intValue() == 1 ? null : "RATE_LIMITED";
        } catch (RuntimeException unavailable) {
            log.warn("浏览上报限流不可用，暂停计数，userId={}", userId);
            return "TEMPORARILY_UNAVAILABLE";
        }
    }
}
