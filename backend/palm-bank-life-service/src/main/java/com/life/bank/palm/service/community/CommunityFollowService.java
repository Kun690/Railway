package com.life.bank.palm.service.community;

import com.life.bank.palm.common.result.PageResult;
import com.life.bank.palm.common.utils.CheckUtil;
import com.life.bank.palm.dao.community.mapper.CommunityFollowMapper;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.dao.user.mapper.UserMapper;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.community.bo.SocialUserBO;
import com.life.bank.palm.service.community.config.CommunitySocialProperties;
import com.life.bank.palm.service.community.social.SocialKeys;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
import org.redisson.api.RScript;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import com.life.bank.palm.dao.rail.RailCaseScope;
import java.util.stream.Collectors;

@Slf4j
@Service
public class CommunityFollowService {
    private static final String CACHE_SET = "if redis.call('EXISTS', KEYS[1]) == 0 then "
            + "redis.call('SADD', KEYS[1], '0'); for i=2,#ARGV do redis.call('SADD',KEYS[1],ARGV[i]); end; "
            + "redis.call('EXPIRE',KEYS[1],tonumber(ARGV[1])); end; return 1";
    private static final String INTERSECTION = "if redis.call('EXISTS',KEYS[1]) == 0 or "
            + "redis.call('EXISTS',KEYS[2]) == 0 then return nil end; return redis.call('SINTER',KEYS[1],KEYS[2])";
    private final CommunityFollowMapper followMapper;
    private final UserMapper userMapper;
    private final RedissonClient redis;
    private final CommunitySocialProperties properties;

    public CommunityFollowService(CommunityFollowMapper followMapper, UserMapper userMapper, RedissonClient redis,
                                  CommunitySocialProperties properties) {
        this.followMapper = followMapper; this.userMapper = userMapper; this.redis = redis;
        this.properties = properties;
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean setFollowing(Integer targetId, boolean following) {
        int currentId = currentUser();
        validTarget(targetId);
        CheckUtil.Biz.INSTANCE.isTrue(currentId != targetId, "不能关注自己");
        CheckUtil.Biz.INSTANCE.noNull(userMapper.lockActiveUserId(currentId), "用户不存在");
        if (following) {
            checkProjectMember(targetId);
            CheckUtil.Biz.INSTANCE.noNull(userMapper.selectOneByIdAndIsDelete(targetId, 0), "用户不存在");
            boolean already = followMapper.followingIds(currentId).contains(targetId);
            if (!already) CheckUtil.Biz.INSTANCE.isTrue(followMapper.countFollowing(currentId) < properties.getMaxFollowing(),
                    "最多关注 " + properties.getMaxFollowing() + " 人，请先取消部分关注");
            followMapper.follow(currentId, targetId);
        } else {
            // May remove a relation to an inactive/deleted target as well.
            followMapper.unfollow(currentId, targetId);
        }
        // Immutable, content-addressed Set keys need no racy after-commit invalidation.
        return following;
    }

    public Map<Integer, Boolean> statuses(List<Integer> targetIds) {
        int currentId = currentUser();
        CheckUtil.Biz.INSTANCE.isTrue(targetIds != null && !targetIds.isEmpty() && targetIds.size() <= 50,
                "用户数量必须在 1 到 50 之间");
        targetIds.forEach(this::validTarget);
        Set<Integer> ids = new HashSet<>(followMapper.followingIds(currentId));
        Map<Integer, Boolean> result = new LinkedHashMap<>();
        targetIds.forEach(id -> result.put(id, ids.contains(id)));
        return result;
    }

    public PageResult<SocialUserBO> relations(boolean followers, int page, int size) {
        validatePage(page, size);
        int currentId = currentUser();
        List<Integer> ids = followMapper.relationPage(currentId, followers, (page - 1) * size, size);
        return PageResult.buildByResult(followMapper.relationCount(currentId, followers), page, size, socialUsers(ids));
    }

    public PageResult<SocialUserBO> common(Integer targetId, int page, int size) {
        validatePage(page, size);
        validTarget(targetId);
        int currentId = currentUser();
        CheckUtil.Biz.INSTANCE.noNull(userMapper.selectOneByIdAndIsDelete(targetId, 0), "用户不存在");
        checkProjectMember(targetId);
        List<Integer> mine = followMapper.followingIds(currentId);
        List<Integer> theirs = followMapper.followingIds(targetId);
        Set<Integer> common = new HashSet<>(mine);
        common.retainAll(theirs);
        try {
            String mineKey = cacheSet(currentId, mine);
            String theirKey = cacheSet(targetId, theirs);
            List<String> cached = redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_ONLY,
                    INTERSECTION, RScript.ReturnType.MULTI, Arrays.<Object>asList(mineKey, theirKey));
            if (cached != null) {
                Set<Integer> cachedIds = cached.stream().filter(id -> !"0".equals(id))
                        .map(Integer::valueOf).collect(Collectors.toSet());
                // Projection corruption must not change the database-backed relation result.
                if (!cachedIds.equals(common)) log.warn("共同关注投影不一致，使用数据库集合，userId={}", currentId);
                else common = cachedIds;
            }
        } catch (RuntimeException unavailable) {
            log.warn("共同关注 Redis 不可用，使用数据库集合，userId={}", currentId);
        }
        List<Integer> ordered = common.stream().sorted().collect(Collectors.toList());
        int offset = (page - 1) * size;
        List<Integer> slice = offset >= ordered.size() ? Collections.emptyList()
                : ordered.subList(offset, Math.min(offset + size, ordered.size()));
        return PageResult.buildByResult(ordered.size(), page, size, socialUsers(slice));
    }

    private String cacheSet(int userId, List<Integer> ids) {
        String key = SocialKeys.follows(userId, ids);
        List<Object> arguments = new ArrayList<>();
        arguments.add(String.valueOf(properties.followingSetTtlWithJitter()));
        ids.forEach(id -> arguments.add(String.valueOf(id)));
        redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_WRITE, CACHE_SET, RScript.ReturnType.INTEGER,
                Collections.<Object>singletonList(key), arguments.toArray());
        return key;
    }

    public Map<Integer, SocialUserBO> authors(List<CommunityPostPO> posts) {
        List<Integer> ids = posts.stream().map(CommunityPostPO::getUserId).distinct().collect(Collectors.toList());
        return users(ids).stream().collect(Collectors.toMap(SocialUserBO::getId, user -> user));
    }

    private List<SocialUserBO> users(List<Integer> ids) {
        if (ids.isEmpty()) return Collections.emptyList();
        // Authors on anonymous public lists do not require querying social tables.
        Map<Integer, UserPO> byId = userMapper.selectUsers(ids, 0).stream()
                .collect(Collectors.toMap(UserPO::getId, user -> user));
        List<SocialUserBO> result = new ArrayList<>();
        for (Integer id : ids) {
            UserPO user = byId.get(id);
            if (user == null) continue;
            SocialUserBO publicUser = new SocialUserBO();
            publicUser.setId(user.getId()); publicUser.setNickname(user.getNickname()); publicUser.setLogo(user.getLogo());
            result.add(publicUser);
        }
        return result;
    }

    private List<SocialUserBO> socialUsers(List<Integer> ids) {
        List<SocialUserBO> result = users(ids);
        if (!result.isEmpty()) {
            Set<Integer> following = new HashSet<>(followMapper.followingIds(currentUser()));
            result.forEach(user -> user.setFollowing(following.contains(user.getId())));
        }
        return result;
    }

    private void checkProjectMember(Integer targetId) {
        RailCaseScope scope = RailCaseScope.current();
        if (scope != null) CheckUtil.Biz.INSTANCE.isTrue(followMapper.eligible(scope.getProject(), targetId), "成员不在当前项目");
    }

    private void validTarget(Integer id) { CheckUtil.Biz.INSTANCE.isTrue(id != null && id > 0, "用户id不合法"); }
    public static int currentUser() {
        Integer id = RequestContextUtil.getCurrentUserId();
        CheckUtil.Biz.INSTANCE.noNull(id, "用户未登录");
        return id;
    }
    private void validatePage(int page, int size) {
        CheckUtil.Biz.INSTANCE.isTrue(page >= 1 && page <= 10000 && size >= 1 && size <= 50, "分页参数不合法");
    }
}
