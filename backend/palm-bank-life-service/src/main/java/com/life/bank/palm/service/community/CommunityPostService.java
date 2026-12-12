package com.life.bank.palm.service.community;

import cn.hutool.core.util.PageUtil;
import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInfo;
import com.life.bank.palm.common.annotations.LogAspectAnnotation;
import com.life.bank.palm.common.result.PageResult;
import com.life.bank.palm.common.utils.CheckUtil;
import com.life.bank.palm.dao.community.mapper.*;
import com.life.bank.palm.dao.community.pojo.*;
import com.life.bank.palm.dao.user.mapper.UserMapper;
import com.life.bank.palm.dao.user.pojo.UserPO;
import com.life.bank.palm.service.community.bo.CollectBO;
import com.life.bank.palm.service.community.bo.CommentBO;
import com.life.bank.palm.service.community.bo.ReplyBO;
import com.life.bank.palm.service.community.bo.PostInteractionBO;
import com.life.bank.palm.service.community.enums.CommentTypeEnum;
import com.life.bank.palm.service.community.enums.EntityTypeEnum;
import com.life.bank.palm.service.community.enums.HotPostEventTypeEnum;
import com.life.bank.palm.service.community.factory.CommunityFactory;
import com.life.bank.palm.service.snowflake.SnowflakeIdUtils;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.life.bank.palm.dao.rail.RailCaseScope;
import com.life.bank.palm.dao.rail.RailTrainingMapper;
import com.life.bank.palm.dao.rail.RailActivity;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 维护者：lkl
 * 社区
 */
@Service
public class CommunityPostService {
    @Autowired
    private CommunityPostMapper communityPostMapper;

    @Autowired
    private ZanDataMapper zanDataMapper;
    @Autowired
    private CollectDataMapper collectDataMapper;
    @Autowired
    private CommentMapper commentDataMapper;
    @Autowired
    private ReplyMapper replyMapper;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private HotPostRankingService hotPostRankingService;

    @Autowired
    private CommunityPostHeatEventMapper communityPostHeatEventMapper;

    @Autowired
    private CommunityFollowMapper communityFollowMapper;

    @Autowired
    private CommunityViewService communityViewService;
    @Autowired
    private RailTrainingMapper training;

    private void validateCase(CommunityPostPO post) {
        RailCaseScope scope = RailCaseScope.current();
        if (scope == null) return;
        CheckUtil.Biz.INSTANCE.isTrue(post.getSectionId() == null || post.getSectionId() == scope.getSection(),
                "请选择当前标段或整个项目");
        if (post.getResourceId() != null) CheckUtil.Biz.INSTANCE.isTrue(
                training.visibleResource(scope.getProject(), post.getResourceId()) > 0, "资料不可见");
        if (post.getActivityId() != null) {
            RailActivity activity = training.activity(post.getActivityId());
            CheckUtil.Biz.INSTANCE.isTrue(activity != null && activity.getProject() == scope.getProject()
                    && activity.getSection() == scope.getSection() && !"OFFICE".equals(activity.getKind()), "培训不在当前标段");
            post.setSectionId(scope.getSection());
        }
    }

    private void checkParent(CommentPO comment) {
        if (RailCaseScope.current() == null) return;
        CheckUtil.Biz.INSTANCE.isTrue(comment != null && comment.getCommentEntityType() == EntityTypeEnum.COMMUNITY_POST.getCode(),
                "评论不可见");
        checkPost(comment.getCommentEntityId());
    }

    private void checkPost(Long postId) {
        if (RailCaseScope.current() != null) CheckUtil.Biz.INSTANCE.noNull(
                communityPostMapper.selectByPrimaryKey(postId), "案例不可见");
    }

    /**
     * 发布接口
     */
    @Transactional(rollbackFor = Exception.class)
    public void createOne(CommunityPostPO communityPostPO) {
        validateCase(communityPostPO);
        communityPostPO.setId(SnowflakeIdUtils.nextId());
        Integer currentUserId = RequestContextUtil.getCurrentUserId();
        CheckUtil.Biz.INSTANCE.noNull(currentUserId, "用户未登录");
        communityPostPO.setUserId(currentUserId);
        // Counters are server-owned facts, never accepted from a publication payload.
        communityPostPO.setViewCnt(0);
        communityPostPO.setZanCnt(0);
        communityPostPO.setCollectCnt(0);
        communityPostPO.setCreateTime(new Date());
        CheckUtil.Biz.INSTANCE.isTrue(communityPostMapper.insertSelective(communityPostPO) == 1, "发布失败");
        CheckUtil.Biz.INSTANCE.isTrue(communityFollowMapper.bumpAuthorRevision(currentUserId) > 0, "发布索引版本更新失败");
    }

    /**
     * 列表接口
     * 这个翻页还有另外一种写法，后面可以给大家当做作业进行使用
     * @return
     */
    public PageResult index(int pageNo, int pageSize) {
        long offset = PageUtil.getStart(pageNo - 1, pageSize);
        int limit = pageSize;
        List<CommunityPostPO> communityPostPOList =
                communityPostMapper.search(null, offset, limit);
        int total = communityPostMapper.searchCount(null);
        return PageResult.buildByResult(total, pageNo, pageSize, communityPostPOList);
    }

    /** Read the current user's reactions and real comment totals in three bounded queries. */
    public List<PostInteractionBO> getInteractionStates(List<Long> postIds) {
        if (RailCaseScope.current() != null) {
            postIds = communityPostMapper.selectByIdIn(postIds).stream().map(CommunityPostPO::getId).collect(Collectors.toList());
            if (postIds.isEmpty()) return Collections.emptyList();
        }
        Map<Long, PostInteractionBO> states = new LinkedHashMap<>();
        for (Long postId : postIds) {
            states.put(postId, new PostInteractionBO(postId));
        }
        int entityType = EntityTypeEnum.COMMUNITY_POST.getCode();
        for (PostCommentCountPO count : commentDataMapper.countByPostIds(postIds, entityType)) {
            PostInteractionBO state = states.get(count.getPostId());
            if (state != null) {
                state.setCommentCount(count.getCommentCount());
            }
        }
        Integer userId = RequestContextUtil.getCurrentUserId();
        if (userId != null) {
            for (Long postId : zanDataMapper.selectLikedPostIds(userId, postIds, entityType)) {
                PostInteractionBO state = states.get(postId);
                if (state != null) {
                    state.setLiked(true);
                }
            }
            for (CollectDataPO collect : collectDataMapper.selectByUserAndPostIds(userId, postIds, entityType)) {
                PostInteractionBO state = states.get(collect.getCollectEntityId());
                if (state != null) {
                    state.setCollectId(collect.getId());
                }
            }
        }
        return new ArrayList<>(states.values());
    }


    public List<CommunityPostPO> search(String keywords, long offset, int limit) {
        List<CommunityPostPO> communityPostPOList =
                communityPostMapper.getByTitleLikeOrderByIdDesc(keywords, offset, limit);
        return communityPostPOList;
    }

    /**
     * 更新文章信息，包含更新ces字段：评论、点赞、收藏
     *
     * @param communityPostPO
     * @return
     */
    public int updateOne(CommunityPostPO communityPostPO) {
        return communityPostMapper.updateByPrimaryKeySelective(communityPostPO);
    }

    public void recordView(long postId) {
        communityViewService.recordView(postId);
    }


    @Transactional(rollbackFor = Exception.class)
    @LogAspectAnnotation
    public void likeOnePost(long postId) {

        CommunityPostPO postPO = communityPostMapper.selectByPrimaryKey(postId);
        CheckUtil.Biz.INSTANCE
                .noNull(postPO, "文章不存在");
        Integer currentUserId = RequestContextUtil.getCurrentUserId();
        CheckUtil.Biz.INSTANCE.isTrue(
                zanDataMapper.countLikeInfo(currentUserId, postId, EntityTypeEnum.COMMUNITY_POST.getCode()) == 0,
                "已经点赞过了");
        ZanDataPO dataPO = CommunityFactory.initLikePo(currentUserId, postId, EntityTypeEnum.COMMUNITY_POST);
        CheckUtil.Biz.INSTANCE.isTrue(zanDataMapper.insertSelective(dataPO) == 1, "点赞失败");
        CheckUtil.Biz.INSTANCE.isTrue(communityPostMapper.updateZanCntById(1, postId) == 1, "点赞计数更新失败");
        Date occurredAt = appendHeatEvent(postId, HotPostEventTypeEnum.LIKE, 1);
        hotPostRankingService.recordLikeAfterCommit(postId, true, occurredAt);
    }

    @Transactional(rollbackFor = Exception.class)
    @LogAspectAnnotation
    public void unLikeOnePost(long postId) {
        CommunityPostPO postPO = communityPostMapper.selectByPrimaryKey(postId);
        CheckUtil.Biz.INSTANCE
                .noNull(postPO, "文章不存在");
        Integer currentUserId = RequestContextUtil.getCurrentUserId();
        CheckUtil.Biz.INSTANCE.isTrue(
                zanDataMapper.deleteLikeInfo(currentUserId, postId, EntityTypeEnum.COMMUNITY_POST.getCode()) == 1,
                "尚未点赞，无需取消");
        CheckUtil.Biz.INSTANCE.isTrue(communityPostMapper.updateZanCntById(-1, postId) == 1, "点赞计数更新失败");
        Date occurredAt = appendHeatEvent(postId, HotPostEventTypeEnum.LIKE, -1);
        hotPostRankingService.recordLikeAfterCommit(postId, false, occurredAt);
    }

    @Transactional(rollbackFor = Exception.class)
    @LogAspectAnnotation
    public Integer collectOnePost(long postId) {
        CommunityPostPO postPO = communityPostMapper.selectByPrimaryKey(postId);
        CheckUtil.Biz.INSTANCE
                .noNull(postPO, "文章不存在");
        List<CollectDataPO> dataPOS = collectDataMapper.checkHasCollect(RequestContextUtil.getCurrentUserId(), postId, EntityTypeEnum.COMMUNITY_POST.getCode());
        CheckUtil.Biz.INSTANCE
                .isTrue(dataPOS.isEmpty(), "已经收藏过了");
        CollectDataPO dataPO = CommunityFactory.initCollect(RequestContextUtil.getCurrentUserId(), postId, EntityTypeEnum.COMMUNITY_POST);
        CheckUtil.Biz.INSTANCE.isTrue(collectDataMapper.insertSelective(dataPO) == 1, "收藏失败");
        CheckUtil.Biz.INSTANCE.isTrue(communityPostMapper.updateCollectCntById(1, postId) == 1, "收藏计数更新失败");
        Date occurredAt = appendHeatEvent(postId, HotPostEventTypeEnum.COLLECT, 1);
        hotPostRankingService.recordCollectAfterCommit(postId, true, occurredAt);

        return dataPO.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    @LogAspectAnnotation
    public void unCollectOnePost(Integer collectId, Long postId) {
        CommunityPostPO postPO = communityPostMapper.selectByPrimaryKey(postId);
        CheckUtil.Biz.INSTANCE
                .noNull(postPO, "文章不存在");
        CollectDataPO dataPO = collectDataMapper.selectOneById(collectId);
        CheckUtil.Biz.INSTANCE
                .noNull(dataPO, "没有收藏过")
                .isTrue(dataPO.getCollectUserId().equals(RequestContextUtil.getCurrentUserId()), "没有权限取消")
                .isTrue(postId.equals(dataPO.getCollectEntityId()), "收藏记录与帖子不匹配")
                .isTrue(Integer.valueOf(EntityTypeEnum.COMMUNITY_POST.getCode()).equals(dataPO.getCollectEntityType()),
                        "收藏类型不匹配");
        CheckUtil.Biz.INSTANCE.isTrue(collectDataMapper.deleteOwnedCollect(
                        collectId,
                        RequestContextUtil.getCurrentUserId(),
                        postId,
                        EntityTypeEnum.COMMUNITY_POST.getCode()) == 1,
                "没有权限取消");
        CheckUtil.Biz.INSTANCE.isTrue(communityPostMapper.updateCollectCntById(-1, postId) == 1,
                "收藏计数更新失败");
        Date occurredAt = appendHeatEvent(postId, HotPostEventTypeEnum.COLLECT, -1);
        hotPostRankingService.recordCollectAfterCommit(postId, false, occurredAt);

    }

    @LogAspectAnnotation
    @Transactional(rollbackFor = Exception.class)
    public Integer comment(String content, CommentTypeEnum commentTypeEnum, Integer replyId, Long postId) {
        CheckUtil.Biz.INSTANCE.isTrue(commentTypeEnum == CommentTypeEnum.COMMENT, "评论类型不合法");
        CommunityPostPO postPO = communityPostMapper.selectByPrimaryKey(postId);
        CheckUtil.Biz.INSTANCE
                .noNull(postPO, "文章不存在");
        CommentPO commentPO = CommunityFactory.initComment(RequestContextUtil.getCurrentUserId(), postId, EntityTypeEnum.COMMUNITY_POST, content);

        CheckUtil.Biz.INSTANCE.isTrue(commentDataMapper.insertSelective(commentPO) == 1, "评论失败");
        Date occurredAt = appendHeatEvent(postId, HotPostEventTypeEnum.COMMENT, 1);
        hotPostRankingService.recordCommentAfterCommit(postId, true, occurredAt);
        return commentPO.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public Integer doReply(Integer commentId, String content, CommentTypeEnum commentTypeEnum, Integer replyId) {
        CheckUtil.Biz.INSTANCE.isTrue(commentTypeEnum == CommentTypeEnum.REPLY, "回复类型不合法");
        CommentPO commentPO = commentDataMapper.selectOneById(commentId);
        checkParent(commentPO);
        CheckUtil.Biz.INSTANCE
                .noNull(commentPO, "评论不存在");

        ReplyPO replyPO = null;
        if (replyId != null) {
            replyPO = replyMapper.selectOneById(replyId);
            CheckUtil.Biz.INSTANCE
                    .noNull(replyPO, "回复不存在")
                    .isTrue(commentId.equals(replyPO.getCommentId()), "回复与评论不匹配");
        }
        Integer replyUserId = replyPO == null ? commentPO.getCommentUserId() : replyPO.getReplierId();

        ReplyPO replyInitPO = CommunityFactory.initReply(RequestContextUtil.getCurrentUserId(), commentId, content, replyUserId, replyId);
        CheckUtil.Biz.INSTANCE.isTrue(replyMapper.insertSelective(replyInitPO) == 1, "回复失败");
        // todo 如果评论表有回复数量的字段，需要去更新

        return replyInitPO.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void doDeleteComment(Integer deleteId) {
        CommentPO commentPO = commentDataMapper.selectOneById(deleteId);
        checkParent(commentPO);
        CheckUtil.Biz.INSTANCE
                .noNull(commentPO, "评论不存在")
                .isTrue(commentPO.getCommentUserId().equals(RequestContextUtil.getCurrentUserId()), "没有权限删除");
        replyMapper.deleteByCommentId(deleteId);
        CheckUtil.Biz.INSTANCE.isTrue(
                commentDataMapper.deleteOwnedComment(deleteId, RequestContextUtil.getCurrentUserId()) == 1,
                "没有权限删除");
        if (Integer.valueOf(EntityTypeEnum.COMMUNITY_POST.getCode()).equals(commentPO.getCommentEntityType())) {
            Date occurredAt = appendHeatEvent(
                    commentPO.getCommentEntityId(), HotPostEventTypeEnum.COMMENT, -1);
            hotPostRankingService.recordCommentAfterCommit(
                    commentPO.getCommentEntityId(), false, occurredAt);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteReply(Integer deleteId) {
        ReplyPO replyPO = replyMapper.selectOneById(deleteId);
        if (RailCaseScope.current() != null && replyPO != null) checkParent(commentDataMapper.selectOneById(replyPO.getCommentId()));
        CheckUtil.Biz.INSTANCE
                .noNull(replyPO, "回复不存在")
                .isTrue(replyPO.getReplierId().equals(RequestContextUtil.getCurrentUserId()), "没有权限删除");
        CheckUtil.Biz.INSTANCE.isTrue(
                replyMapper.deleteOwnedReply(deleteId, RequestContextUtil.getCurrentUserId()) == 1,
                "没有权限删除");
    }

    private Date appendHeatEvent(long postId, HotPostEventTypeEnum eventType, int eventDelta) {
        CommunityPostHeatEventPO event = new CommunityPostHeatEventPO();
        event.setId(SnowflakeIdUtils.nextId());
        event.setPostId(postId);
        event.setEventType(eventType.getCode());
        event.setEventDelta(eventDelta);
        event.setOccurredAt(new Date());
        CheckUtil.Biz.INSTANCE.isTrue(communityPostHeatEventMapper.insert(event) == 1,
                "热度事件记录失败");
        return event.getOccurredAt();
    }

    public PageInfo<CollectBO> pageSearchMyCollect(Integer pageNo, Integer pageSize) {
        try (Page<CollectDataPO> ignored = PageHelper.startPage(pageNo, pageSize)) {
            List<CollectDataPO> dataPOS = collectDataMapper.selectByCollectUserId(RequestContextUtil.getCurrentUserId());

            if (CollectionUtils.isEmpty(dataPOS)) {
                return PageInfo.emptyPageInfo();
            }

            PageInfo<CollectDataPO> pageInfo = PageInfo.of(dataPOS);
            List<Long> postId = dataPOS.stream().map(CollectDataPO::getCollectEntityId).collect(Collectors.toList());
            List<CommunityPostPO> communityPostPOS = communityPostMapper.selectByIdIn(postId);
            Map<Long, CommunityPostPO> postPOMap = communityPostPOS.stream()
                    .collect(Collectors.toMap(CommunityPostPO::getId, Function.identity(), (o1, o2) -> o1));
            List<CollectBO> bos = dataPOS.stream().map(ele -> CommunityFactory.toBO(ele, postPOMap.get(ele.getCollectEntityId())))
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());

            PageInfo<CollectBO> boPageInfo = PageInfo.of(bos);
            boPageInfo.setTotal(pageInfo.getTotal());
            boPageInfo.setPages(pageInfo.getPages());
            boPageInfo.setPageNum(pageInfo.getPageNum());
            return boPageInfo;
        }
    }

    public PageInfo<CommentBO> pageSearchComment(Long postId, Integer pageNo, Integer pageSize) {

        checkPost(postId);
        try (Page<CommentPO> ignored = PageHelper.startPage(pageNo, pageSize)) {
            List<CommentPO> commentPOS = commentDataMapper.pageSearchComment(postId, EntityTypeEnum.COMMUNITY_POST.getCode());
            PageInfo<CommentPO> poPageInfo = PageInfo.of(commentPOS);

            if (CollectionUtils.isEmpty(commentPOS)) {
                return PageInfo.emptyPageInfo();
            }
            List<Integer> userIds = commentPOS.stream().map(CommentPO::getCommentUserId).collect(Collectors.toList());

            List<UserPO> pos = userMapper.selectUsers(userIds, NumberUtils.INTEGER_ZERO);
            Map<Integer, UserPO> userPOMap = pos.stream()
                    .collect(Collectors.toMap(UserPO::getId, Function.identity(), (o1, o2) -> o1));
            List<CommentBO> bos = commentPOS.stream().map(ele -> CommunityFactory.toBO(ele, userPOMap.get(ele.getCommentUserId())))
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());

            PageInfo<CommentBO> boPageInfo = PageInfo.of(bos);
            boPageInfo.setTotal(poPageInfo.getTotal());
            boPageInfo.setPages(poPageInfo.getPages());
            boPageInfo.setPageNum(poPageInfo.getPageNum());
            return boPageInfo;
        }
    }

    public PageInfo<ReplyBO> pageSearchReply(Integer commentId, Integer pageNo, Integer pageSize) {
        if (RailCaseScope.current() != null) checkParent(commentDataMapper.selectOneById(commentId));
        try (Page<ReplyPO> ignored = PageHelper.startPage(pageNo, pageSize)) {
            List<ReplyPO> replyPOS = replyMapper.pageSearchReply(commentId, NumberUtils.INTEGER_ZERO);
            PageInfo<ReplyPO> poPageInfo = PageInfo.of(replyPOS);

            if (CollectionUtils.isEmpty(replyPOS)) {
                return PageInfo.emptyPageInfo();
            }
            List<Integer> userIds = replyPOS.stream().map(ReplyPO::getReplierId).collect(Collectors.toList());
            List<Integer> repliedUserIds = replyPOS.stream().map(ReplyPO::getRepliedUserId).collect(Collectors.toList());
            userIds.addAll(repliedUserIds);

            List<UserPO> pos = userMapper.selectUsers(userIds, NumberUtils.INTEGER_ZERO);
            Map<Integer, UserPO> userPOMap = pos.stream()
                    .collect(Collectors.toMap(UserPO::getId, Function.identity(), (o1, o2) -> o1));

            List<ReplyBO> bos = replyPOS.stream().map(ele -> CommunityFactory.toBO(ele, userPOMap))
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());
            PageInfo<ReplyBO> boPageInfo = PageInfo.of(bos);
            boPageInfo.setTotal(poPageInfo.getTotal());
            boPageInfo.setPages(poPageInfo.getPages());
            boPageInfo.setPageNum(poPageInfo.getPageNum());
            return boPageInfo;
        }
    }
}
