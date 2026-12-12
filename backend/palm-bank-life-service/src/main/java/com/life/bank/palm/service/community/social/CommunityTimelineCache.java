package com.life.bank.palm.service.community.social;

import com.life.bank.palm.dao.community.mapper.CommunityPostMapper;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.service.community.config.CommunitySocialProperties;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Component;
import java.util.*;
import java.util.stream.Collectors;

/** Bounded, versioned author index. All ZSet scores are zero; the fixed-width member is (time,id). */
@Slf4j
@Component
public class CommunityTimelineCache {
    static final String READ = "local meta=redis.call('GET',KEYS[2]); if not meta then return {} end; "
            + "local floor,count=string.match(meta,'^(.*)|(%d+)$'); "
            + "if not floor or redis.call('ZCARD',KEYS[1]) ~= tonumber(count) then return {} end; "
            + "local result={floor}; local members=redis.call('ZREVRANGEBYLEX',KEYS[1],"
            + "'('..ARGV[1],'-','LIMIT',0,tonumber(ARGV[2])); for _,m in ipairs(members) do table.insert(result,m); end; return result";
    static final String WRITE = "redis.call('DEL',KEYS[1]); for i=3,#ARGV do redis.call('ZADD',KEYS[1],0,ARGV[i]); end; "
            + "redis.call('EXPIRE',KEYS[1],tonumber(ARGV[1])); redis.call('SET',KEYS[2],ARGV[2],'EX',tonumber(ARGV[1])); return 1";
    private final RedissonClient redis;
    private final CommunityPostMapper posts;
    private final CommunitySocialProperties properties;

    public CommunityTimelineCache(RedissonClient redis, CommunityPostMapper posts, CommunitySocialProperties properties) {
        this.redis = redis; this.posts = posts; this.properties = properties;
    }

    public List<CommunityPostPO> page(int authorId, long revision, FeedCursor cursor, int limit) {
        String key = SocialKeys.timeline(authorId, revision);
        List<Object> keys = Arrays.<Object>asList(key, key + ":meta");
        List<String> cached;
        try {
            cached = redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_ONLY, READ, RScript.ReturnType.MULTI,
                    keys, cursor.boundary(), String.valueOf(limit));
        } catch (RuntimeException unavailable) {
            log.warn("作者时间线缓存不可用，降级数据库，authorId={}", authorId);
            return databasePage(authorId, cursor, limit);
        }
        if (cached == null || cached.isEmpty()) {
            int capacity = properties.getTimelineCapacity();
            List<CommunityPostPO> recent = posts.authorTimeline(authorId, null, null, null, capacity + 1);
            int indexedSize = Math.min(capacity, recent.size());
            String floor = recent.size() <= capacity ? "COMPLETE" : FeedCursor.member(recent.get(indexedSize - 1));
            List<Object> arguments = new ArrayList<>();
            arguments.add(String.valueOf(properties.timelineTtlWithJitter())); arguments.add(floor + "|" + indexedSize);
            recent.subList(0, indexedSize).forEach(post -> arguments.add(FeedCursor.member(post)));
            try {
                redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_WRITE, WRITE, RScript.ReturnType.INTEGER,
                        keys, arguments.toArray());
            } catch (RuntimeException unavailable) { log.warn("作者时间线缓存重建失败，authorId={}", authorId); }
            List<CommunityPostPO> result = recent.subList(0, indexedSize).stream()
                    .filter(post -> post.getId() <= cursor.getSnapshotMaxId())
                    .filter(post -> FeedCursor.member(post).compareTo(cursor.boundary()) < 0)
                    .limit(limit).collect(Collectors.toList());
            return !"COMPLETE".equals(floor) && result.size() < limit
                    ? databasePage(authorId, cursor, limit) : result;
        }
        try {
            String floor = cached.get(0);
            if (!"COMPLETE".equals(floor) && !floor.matches("[0-9]{19}:[0-9]{19}"))
                return databasePage(authorId, cursor, limit);
            if (!"COMPLETE".equals(floor) && (cursor.boundary().compareTo(floor) <= 0 || cached.size() - 1 < limit))
                return databasePage(authorId, cursor, limit);
            List<Long> ids = new ArrayList<>();
            for (String member : cached.subList(1, cached.size())) {
                if (!member.matches("[0-9]{19}:[0-9]{19}") || member.compareTo(cursor.boundary()) >= 0)
                    return databasePage(authorId, cursor, limit);
                long id = Long.parseLong(member.substring(20));
                if (id <= 0 || id > cursor.getSnapshotMaxId()) return databasePage(authorId, cursor, limit);
                ids.add(id);
            }
            if (ids.isEmpty()) return Collections.emptyList();
            Map<Long, CommunityPostPO> byId = posts.selectByIdIn(ids).stream()
                    .collect(Collectors.toMap(CommunityPostPO::getId, post -> post));
            List<CommunityPostPO> result = new ArrayList<>();
            for (int i = 0; i < ids.size(); i++) {
                CommunityPostPO post = byId.get(ids.get(i));
                // Deleted/moved/retimed posts must neither leak another author's posts nor hide older valid posts.
                if (post == null || !Integer.valueOf(authorId).equals(post.getUserId())
                        || !FeedCursor.member(post).equals(cached.get(i + 1))) return databasePage(authorId, cursor, limit);
                result.add(post);
            }
            return result;
        } catch (IllegalArgumentException corrupt) { return databasePage(authorId, cursor, limit); }
    }

    private List<CommunityPostPO> databasePage(int authorId, FeedCursor cursor, int limit) {
        return posts.authorTimeline(authorId, cursor.getSnapshotMaxId(),
                new Date(cursor.getBeforeTime()), cursor.getBeforeId(), limit);
    }
}
