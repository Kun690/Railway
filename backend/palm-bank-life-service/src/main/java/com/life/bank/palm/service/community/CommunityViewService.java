package com.life.bank.palm.service.community;

import com.life.bank.palm.common.utils.CheckUtil;
import com.life.bank.palm.dao.community.mapper.CommunityPostMapper;
import com.life.bank.palm.dao.community.mapper.CommunityPostHeatEventMapper;
import com.life.bank.palm.dao.community.mapper.CommunityPostViewMapper;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.dao.community.pojo.CommunityPostHeatEventPO;
import com.life.bank.palm.service.community.bo.PostViewBO;
import com.life.bank.palm.service.community.enums.HotPostEventTypeEnum;
import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Date;

@Service
public class CommunityViewService {
    private final CommunityPostMapper posts;
    private final CommunityPostViewMapper views;
    private final CommunityPostHeatEventMapper events;
    private final HotPostRankingService hot;
    private final CommunityViewGate gate;
    public CommunityViewService(CommunityPostMapper posts, CommunityPostViewMapper views,
            CommunityPostHeatEventMapper events, HotPostRankingService hot, CommunityViewGate gate) {
        this.posts = posts; this.views = views; this.events = events; this.hot = hot; this.gate = gate;
    }
    static String viewDay(Instant now) {
        // ISO date binds into MySQL DATE without a java.sql.Date/JDBC timezone conversion.
        return now.atZone(ZoneId.of("Asia/Shanghai")).toLocalDate().toString();
    }

    @Transactional(rollbackFor = Exception.class)
    public PostViewBO recordView(long postId) {
        Integer userId = RequestContextUtil.getCurrentUserId();
        CheckUtil.Biz.INSTANCE.noNull(userId, "用户未登录").isTrue(postId > 0, "帖子id不合法");
        String rejection = gate.acquire(userId);
        if (rejection != null) return new PostViewBO(false, null, rejection);
        Instant now = Instant.now();
        CommunityPostPO post = posts.selectByPrimaryKey(postId);
        CheckUtil.Biz.INSTANCE.noNull(post, "文章不存在");
        if (userId.equals(post.getUserId())) return new PostViewBO(false, post.getViewCnt(), "SELF_VIEW");
        try {
            CheckUtil.Biz.INSTANCE.isTrue(views.insert(postId, userId, viewDay(now)) == 1, "浏览记录写入失败");
        } catch (DuplicateKeyException alreadyCounted) {
            // MySQL rolls back the duplicate INSERT statement, not this transaction.
            return new PostViewBO(false, views.currentViewCount(postId), "ALREADY_COUNTED");
        }
        CheckUtil.Biz.INSTANCE.isTrue(posts.updateViewCntById(1, postId) == 1, "浏览计数更新失败");
        CommunityPostHeatEventPO event = new CommunityPostHeatEventPO();
        event.setId(SnowflakeIdUtils.nextId()); event.setPostId(postId);
        event.setEventType(HotPostEventTypeEnum.VIEW.getCode()); event.setEventDelta(1); event.setOccurredAt(Date.from(now));
        CheckUtil.Biz.INSTANCE.isTrue(events.insert(event) == 1, "热度事件记录失败");
        hot.recordViewAfterCommit(postId, event.getOccurredAt());
        return new PostViewBO(true, views.currentViewCount(postId), "COUNTED");
    }
}
