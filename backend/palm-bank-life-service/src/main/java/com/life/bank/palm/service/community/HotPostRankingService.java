package com.life.bank.palm.service.community;

import com.life.bank.palm.dao.rail.RailCaseScope;
import com.life.bank.palm.common.utils.CheckUtil;
import com.life.bank.palm.dao.community.mapper.CommunityPostHeatEventMapper;
import com.life.bank.palm.dao.community.mapper.CommunityPostMapper;
import com.life.bank.palm.dao.community.pojo.CommunityPostHeatEventPO;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.service.community.bo.HotPostRankBO;
import com.life.bank.palm.service.community.config.HotPostExecutorConfig;
import com.life.bank.palm.service.community.config.HotPostProperties;
import com.life.bank.palm.service.community.constant.HotPostCacheKeys;
import com.life.bank.palm.service.community.enums.HotPostEventTypeEnum;
import com.life.bank.palm.service.community.enums.HotPostRangeEnum;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RScoredSortedSet;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.client.protocol.ScoredEntry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StreamUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

@Slf4j
@Service
public class HotPostRankingService {

    private static final String CHANGE_SCRIPT_PATH = "lua/hot_post_score_change.lua";
    private static final String REBUILD_SCRIPT_PATH = "lua/hot_post_ranking_rebuild.lua";
    private static final double SCORE_EPSILON = 0.000000001D;

    private final RedissonClient redissonClient;
    private final CommunityPostMapper communityPostMapper;
    private final CommunityPostHeatEventMapper communityPostHeatEventMapper;
    private final HotPostProperties properties;
    private final Executor cleanupExecutor;
    private final Clock clock;
    private final String changeScript;
    private final String rebuildScript;

    @Autowired
    public HotPostRankingService(RedissonClient redissonClient,
                                 CommunityPostMapper communityPostMapper,
                                 CommunityPostHeatEventMapper communityPostHeatEventMapper,
                                 HotPostProperties properties,
                                 @Qualifier(HotPostExecutorConfig.CLEANUP_EXECUTOR) Executor cleanupExecutor) {
        this(redissonClient, communityPostMapper, communityPostHeatEventMapper, properties, cleanupExecutor,
                Clock.systemDefaultZone(), loadScript(CHANGE_SCRIPT_PATH), loadScript(REBUILD_SCRIPT_PATH));
    }

    HotPostRankingService(RedissonClient redissonClient,
                          CommunityPostMapper communityPostMapper,
                          CommunityPostHeatEventMapper communityPostHeatEventMapper,
                          HotPostProperties properties,
                          Executor cleanupExecutor,
                          Clock clock) {
        this(redissonClient, communityPostMapper, communityPostHeatEventMapper, properties, cleanupExecutor, clock,
                loadScript(CHANGE_SCRIPT_PATH), loadScript(REBUILD_SCRIPT_PATH));
    }

    HotPostRankingService(RedissonClient redissonClient,
                          CommunityPostMapper communityPostMapper,
                          CommunityPostHeatEventMapper communityPostHeatEventMapper,
                          HotPostProperties properties,
                          Executor cleanupExecutor,
                          Clock clock,
                          String changeScript,
                          String rebuildScript) {
        this.redissonClient = redissonClient;
        this.communityPostMapper = communityPostMapper;
        this.communityPostHeatEventMapper = communityPostHeatEventMapper;
        this.properties = properties;
        this.cleanupExecutor = cleanupExecutor;
        this.clock = clock;
        this.changeScript = changeScript;
        this.rebuildScript = rebuildScript;
    }

    public void recordViewAfterCommit(long postId) {
        recordViewAfterCommit(postId, Date.from(clock.instant()));
    }

    public void recordViewAfterCommit(long postId, Date occurredAt) {
        changeScoreAfterCommit(postId, properties.getViewScore(), occurredAt);
    }

    public void recordLikeAfterCommit(long postId, boolean added) {
        recordLikeAfterCommit(postId, added, Date.from(clock.instant()));
    }

    public void recordLikeAfterCommit(long postId, boolean added, Date occurredAt) {
        changeScoreAfterCommit(postId, signed(properties.getLikeScore(), added), occurredAt);
    }

    public void recordCollectAfterCommit(long postId, boolean added) {
        recordCollectAfterCommit(postId, added, Date.from(clock.instant()));
    }

    public void recordCollectAfterCommit(long postId, boolean added, Date occurredAt) {
        changeScoreAfterCommit(postId, signed(properties.getCollectScore(), added), occurredAt);
    }

    public void recordCommentAfterCommit(long postId, boolean added) {
        recordCommentAfterCommit(postId, added, Date.from(clock.instant()));
    }

    public void recordCommentAfterCommit(long postId, boolean added, Date occurredAt) {
        changeScoreAfterCommit(postId, signed(properties.getCommentScore(), added), occurredAt);
    }

    public List<HotPostRankBO> getHotPosts(String rangeValue, Integer requestedLimit) {
        HotPostRangeEnum range = HotPostRangeEnum.parse(rangeValue);
        int limit = normalizeLimit(requestedLimit);
        try {
            String key = rankingKey(range);
            RScoredSortedSet<String> ranking = redissonClient.getScoredSortedSet(key, StringCodec.INSTANCE);
            if (!ranking.isExists()) {
                rebuild(range);
            }
            if (RailCaseScope.current() != null) {
                List<HotPostRankBO> visible = new ArrayList<>();
                for (int offset = 0; visible.size() < limit; offset += limit) {
                    Collection<ScoredEntry<String>> chunk = ranking.entryRangeReversed(offset, offset + limit - 1);
                    if (chunk == null || chunk.isEmpty()) break;
                    for (HotPostRankBO item : assembleRankedPosts(key, chunk)) {
                        visible.add(new HotPostRankBO(item.getPost(), visible.size() + 1, item.getHeatScore()));
                        if (visible.size() == limit) break;
                    }
                    if (chunk.size() < limit) break;
                }
                return visible.isEmpty() ? fallback(limit) : visible;
            }
            Collection<ScoredEntry<String>> entries = ranking.entryRangeReversed(0, limit - 1);
            if (entries == null || entries.isEmpty()) {
                return fallback(limit);
            }
            return assembleRankedPosts(key, entries);
        } catch (RuntimeException exception) {
            log.warn("读取社区热帖榜失败，降级为普通帖子列表，range={}", rangeValue, exception);
            return fallback(limit);
        }
    }

    public int rebuild(String rangeValue) {
        return rebuild(HotPostRangeEnum.parse(rangeValue));
    }

    public int rebuild(HotPostRangeEnum range) {
        Date rangeStart = Date.from(rangeStart(range)
                .atStartOfDay(clock.getZone()).toInstant());
        List<CommunityPostHeatEventPO> events = communityPostHeatEventMapper.selectSince(rangeStart);
        if (events == null) {
            events = Collections.emptyList();
        }

        List<ScoreSnapshot> snapshots = replayScores(events).entrySet().stream()
                .map(entry -> new ScoreSnapshot(entry.getKey(), entry.getValue()))
                .filter(snapshot -> snapshot.score > 0D)
                .sorted(Comparator.comparingDouble((ToDoubleFunction<ScoreSnapshot>) snapshot -> snapshot.score)
                        .reversed()
                        .thenComparing(Comparator.comparingLong((ScoreSnapshot snapshot) -> snapshot.postId)
                                .reversed()))
                .limit(properties.getRebuildLimit())
                .collect(Collectors.toList());

        List<Object> arguments = new ArrayList<>(1 + snapshots.size() * 2);
        arguments.add(String.valueOf(retentionSeconds(range)));
        for (ScoreSnapshot snapshot : snapshots) {
            arguments.add(String.valueOf(snapshot.postId));
            arguments.add(String.valueOf(snapshot.score));
        }
        Number count = redissonClient.getScript(StringCodec.INSTANCE).eval(
                RScript.Mode.READ_WRITE,
                rebuildScript,
                RScript.ReturnType.INTEGER,
                Collections.<Object>singletonList(rankingKey(range)),
                arguments.toArray());
        int rebuilt = count == null ? 0 : count.intValue();
        log.info("社区热帖榜重建完成，range={}，count={}", range.getValue(), rebuilt);
        return rebuilt;
    }

    String rankingKey(HotPostRangeEnum range) {
        LocalDate today = LocalDate.now(clock);
        return range == HotPostRangeEnum.DAILY
                ? HotPostCacheKeys.daily(today)
                : HotPostCacheKeys.weekly(today);
    }

    private void changeScoreAfterCommit(long postId, double delta, Date occurredAt) {
        CheckUtil.Biz.INSTANCE.noNull(occurredAt, "热度事件时间不能为空");
        LocalDate eventDate = occurredAt.toInstant().atZone(clock.getZone()).toLocalDate();
        Runnable update = () -> applyScoreChange(postId, delta, eventDate);
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    update.run();
                }
            });
            return;
        }
        update.run();
    }

    private void applyScoreChange(long postId, double delta, LocalDate eventDate) {
        List<Object> keys = new ArrayList<>(2);
        keys.add(HotPostCacheKeys.daily(eventDate));
        keys.add(HotPostCacheKeys.weekly(eventDate));
        try {
            redissonClient.getScript(StringCodec.INSTANCE).eval(
                    RScript.Mode.READ_WRITE,
                    changeScript,
                    RScript.ReturnType.INTEGER,
                    keys,
                    String.valueOf(postId),
                    String.valueOf(delta),
                    String.valueOf(TimeUnit.DAYS.toSeconds(properties.getDailyRetentionDays())),
                    String.valueOf(TimeUnit.DAYS.toSeconds(properties.getWeeklyRetentionDays())));
        } catch (RuntimeException exception) {
            log.error("社区热度更新失败，不回滚事实事务，postId={}，delta={}", postId, delta, exception);
        }
    }

    private List<HotPostRankBO> assembleRankedPosts(String key,
                                                     Collection<ScoredEntry<String>> entries) {
        List<ScoredEntry<String>> ordered = new ArrayList<>(entries);
        List<Long> postIds = new ArrayList<>(ordered.size());
        Map<String, Long> memberIds = new HashMap<>();
        List<String> invalidMembers = new ArrayList<>();
        for (ScoredEntry<String> entry : ordered) {
            try {
                long postId = Long.parseLong(entry.getValue());
                postIds.add(postId);
                memberIds.put(entry.getValue(), postId);
            } catch (NumberFormatException exception) {
                invalidMembers.add(entry.getValue());
            }
        }
        if (postIds.isEmpty()) {
            scheduleCleanup(key, invalidMembers);
            return Collections.emptyList();
        }

        List<CommunityPostPO> posts = communityPostMapper.selectByIdIn(postIds);
        Map<Long, CommunityPostPO> postsById = posts == null
                ? Collections.emptyMap()
                : posts.stream().filter(Objects::nonNull)
                .collect(Collectors.toMap(CommunityPostPO::getId, post -> post, (left, right) -> left));

        List<String> missingMembers = new ArrayList<>(invalidMembers);
        List<HotPostRankBO> result = new ArrayList<>(ordered.size());
        int rank = 0;
        for (ScoredEntry<String> entry : ordered) {
            rank++;
            Long postId = memberIds.get(entry.getValue());
            CommunityPostPO post = postId == null ? null : postsById.get(postId);
            if (post == null) {
                missingMembers.add(entry.getValue());
                continue;
            }
            result.add(new HotPostRankBO(post, rank, roundScore(entry.getScore())));
        }
        scheduleCleanup(key, RailCaseScope.current() == null ? missingMembers : invalidMembers);
        return result;
    }

    private List<HotPostRankBO> fallback(int limit) {
        List<CommunityPostPO> posts = communityPostMapper.search(null, 0L, limit);
        if (posts == null || posts.isEmpty()) {
            return Collections.emptyList();
        }
        List<HotPostRankBO> result = new ArrayList<>(posts.size());
        int rank = 0;
        for (CommunityPostPO post : posts) {
            result.add(new HotPostRankBO(post, ++rank, 0D));
        }
        return result;
    }

    private void scheduleCleanup(String key, List<String> members) {
        if (members.isEmpty()) {
            return;
        }
        try {
            cleanupExecutor.execute(() -> {
                try {
                    RScoredSortedSet<String> ranking = redissonClient.getScoredSortedSet(key, StringCodec.INSTANCE);
                    for (String member : members) {
                        ranking.remove(member);
                    }
                } catch (RuntimeException exception) {
                    log.warn("异步清理社区热帖榜失效成员失败，key={}，members={}", key, members, exception);
                }
            });
        } catch (RuntimeException exception) {
            log.warn("提交社区热帖榜清理任务失败，key={}，members={}", key, members, exception);
        }
    }

    private int normalizeLimit(Integer requestedLimit) {
        int limit = requestedLimit == null ? properties.getDefaultLimit() : requestedLimit;
        CheckUtil.Biz.INSTANCE.isTrue(limit > 0 && limit <= properties.getMaxLimit(),
                "limit 必须在 1 到 " + properties.getMaxLimit() + " 之间");
        return limit;
    }

    private LocalDate rangeStart(HotPostRangeEnum range) {
        LocalDate today = LocalDate.now(clock);
        return range == HotPostRangeEnum.DAILY
                ? today
                : today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private long retentionSeconds(HotPostRangeEnum range) {
        int days = range == HotPostRangeEnum.DAILY
                ? properties.getDailyRetentionDays()
                : properties.getWeeklyRetentionDays();
        return TimeUnit.DAYS.toSeconds(days);
    }

    Map<Long, Double> replayScores(List<CommunityPostHeatEventPO> events) {
        Map<Long, Double> scores = new HashMap<>();
        for (CommunityPostHeatEventPO event : events) {
            if (event == null || event.getPostId() == null
                    || event.getEventType() == null || event.getEventDelta() == null) {
                log.warn("跳过字段不完整的社区热度事件，event={}", event);
                continue;
            }
            Double unitScore = eventScore(event.getEventType());
            if (unitScore == null) {
                log.warn("跳过未知类型的社区热度事件，eventId={}，eventType={}",
                        event.getId(), event.getEventType());
                continue;
            }
            double current = scores.getOrDefault(event.getPostId(), 0D);
            double updated = current + unitScore * event.getEventDelta();
            if (updated <= SCORE_EPSILON) {
                scores.remove(event.getPostId());
            } else {
                scores.put(event.getPostId(), updated);
            }
        }
        return scores;
    }

    private Double eventScore(int eventType) {
        if (eventType == HotPostEventTypeEnum.VIEW.getCode()) {
            return properties.getViewScore();
        }
        if (eventType == HotPostEventTypeEnum.LIKE.getCode()) {
            return properties.getLikeScore();
        }
        if (eventType == HotPostEventTypeEnum.COLLECT.getCode()) {
            return properties.getCollectScore();
        }
        if (eventType == HotPostEventTypeEnum.COMMENT.getCode()) {
            return properties.getCommentScore();
        }
        return null;
    }

    private static double signed(double value, boolean added) {
        return added ? value : -value;
    }

    private static double roundScore(double value) {
        return Math.round(value * 10D) / 10D;
    }

    private static String loadScript(String path) {
        try {
            return StreamUtils.copyToString(new ClassPathResource(path).getInputStream(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("无法加载 Lua 脚本: " + path, exception);
        }
    }

    private static final class ScoreSnapshot {
        private final long postId;
        private final double score;

        private ScoreSnapshot(long postId, double score) {
            this.postId = postId;
            this.score = score;
        }
    }
}
