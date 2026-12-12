package com.life.bank.palm.service.community;

import com.life.bank.palm.common.utils.CheckUtil;
import com.life.bank.palm.dao.community.mapper.CommunityFollowMapper;
import com.life.bank.palm.dao.community.mapper.CommunityPostMapper;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.dao.community.pojo.FollowAuthorPO;
import com.life.bank.palm.service.community.bo.FollowingFeedBO;
import com.life.bank.palm.service.community.config.CommunitySocialProperties;
import com.life.bank.palm.service.community.social.CommunityTimelineCache;
import com.life.bank.palm.service.community.social.FeedCursor;
import com.life.bank.palm.service.community.social.SocialKeys;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class CommunityFeedService {
    private final CommunityFollowMapper follows;
    private final CommunityPostMapper posts;
    private final CommunityTimelineCache timelines;
    private final CommunitySocialProperties properties;
    public CommunityFeedService(CommunityFollowMapper follows, CommunityPostMapper posts, CommunityTimelineCache timelines,
                                CommunitySocialProperties properties) {
        this.follows = follows; this.posts = posts; this.timelines = timelines;
        this.properties = properties;
    }
    public FollowingFeedBO following(String encodedCursor, int limit) {
        CheckUtil.Biz.INSTANCE.isTrue(limit > 0 && limit <= 20, "信息流每页数量必须在 1 到 20 之间");
        int currentId = CommunityFollowService.currentUser();
        List<FollowAuthorPO> authors = follows.followingAuthors(currentId);
        CheckUtil.Biz.INSTANCE.isTrue(authors.size() <= properties.getMaxFollowing(), "关注数量超出信息流上限");
        String fingerprint = SocialKeys.fingerprint(authors.stream().map(FollowAuthorPO::getUserId).collect(Collectors.toList()));
        FeedCursor cursor;
        if (StringUtils.isNotBlank(encodedCursor)) cursor = FeedCursor.decode(encodedCursor, currentId, fingerprint);
        else {
            cursor = new FeedCursor(); cursor.setUserId(currentId); cursor.setRelationFingerprint(fingerprint);
            cursor.setSnapshotMaxId(authors.isEmpty() ? 0 : posts.maxPostId());
            cursor.setSnapshotTime(System.currentTimeMillis()); cursor.setBeforeTime(cursor.getSnapshotTime());
            cursor.setBeforeId(Long.MAX_VALUE);
        }
        Map<Long, CommunityPostPO> candidates = new HashMap<>();
        for (FollowAuthorPO author : authors) {
            for (CommunityPostPO post : timelines.page(author.getUserId(), author.getRevision(), cursor, limit + 1))
                candidates.put(post.getId(), post);
        }
        List<CommunityPostPO> ordered = candidates.values().stream()
                .sorted(Comparator.comparing(CommunityPostPO::getCreateTime).reversed()
                        .thenComparing(Comparator.comparing(CommunityPostPO::getId).reversed()))
                .limit(limit + 1L).collect(Collectors.toList());
        FollowingFeedBO result = new FollowingFeedBO();
        result.setHasMore(ordered.size() > limit);
        result.setResult(new ArrayList<>(ordered.subList(0, Math.min(limit, ordered.size()))));
        if (result.isHasMore()) {
            cursor.advance(result.getResult().get(result.getResult().size() - 1));
            result.setNextCursor(cursor.encode());
        }
        return result;
    }
}
