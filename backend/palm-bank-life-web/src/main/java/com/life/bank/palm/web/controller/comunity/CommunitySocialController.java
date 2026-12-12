package com.life.bank.palm.web.controller.comunity;

import com.life.bank.palm.common.result.CommonResponse;
import com.life.bank.palm.common.result.PageResult;
import com.life.bank.palm.common.utils.CheckUtil;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.service.community.CommunityFeedService;
import com.life.bank.palm.service.community.CommunityFollowService;
import com.life.bank.palm.service.community.bo.FollowingFeedBO;
import com.life.bank.palm.service.community.bo.SocialUserBO;
import com.life.bank.palm.web.anotations.LoginRequired;
import com.life.bank.palm.web.controller.comunity.convertor.CommunityPostVoConvertor;
import com.life.bank.palm.web.controller.comunity.vo.CommunityAuthorVO;
import com.life.bank.palm.web.controller.comunity.vo.CommunityPostVo;
import com.life.bank.palm.web.controller.comunity.vo.FollowingFeedVO;
import io.swagger.annotations.Api;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@Api(tags = "社区关注与信息流")
@RestController
@RequestMapping("community")
public class CommunitySocialController {
    private final CommunityFollowService follows;
    private final CommunityFeedService feed;
    public CommunitySocialController(CommunityFollowService follows, CommunityFeedService feed) { this.follows = follows; this.feed = feed; }

    @LoginRequired @PostMapping("follows/{userId}")
    public CommonResponse<Boolean> follow(@PathVariable Integer userId) {
        return CommonResponse.buildSuccess(follows.setFollowing(userId, true));
    }
    @LoginRequired @DeleteMapping("follows/{userId}")
    public CommonResponse<Boolean> unfollow(@PathVariable Integer userId) {
        return CommonResponse.buildSuccess(follows.setFollowing(userId, false));
    }
    @LoginRequired @PostMapping("follows/status")
    public CommonResponse<Map<Integer, Boolean>> statuses(@RequestBody List<Integer> userIds) {
        return CommonResponse.buildSuccess(follows.statuses(userIds));
    }
    @LoginRequired @GetMapping("follows")
    public CommonResponse<PageResult<SocialUserBO>> relations(@RequestParam(defaultValue = "following") String kind,
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "10") int pageSize) {
        CheckUtil.Biz.INSTANCE.isTrue("following".equals(kind) || "followers".equals(kind), "关系类型不合法");
        return CommonResponse.buildSuccess(follows.relations("followers".equals(kind), pageNo, pageSize));
    }
    @LoginRequired @GetMapping("follows/{userId}/common")
    public CommonResponse<PageResult<SocialUserBO>> common(@PathVariable Integer userId,
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "10") int pageSize) {
        return CommonResponse.buildSuccess(follows.common(userId, pageNo, pageSize));
    }
    @LoginRequired @GetMapping("feed/following")
    public CommonResponse<FollowingFeedVO> following(@RequestParam(required = false) String cursor,
                                                   @RequestParam(defaultValue = "10") int limit) {
        FollowingFeedBO page = feed.following(cursor, limit);
        FollowingFeedVO result = new FollowingFeedVO();
        result.setResult(publicPosts(page.getResult(), follows));
        result.setNextCursor(page.getNextCursor()); result.setHasMore(page.isHasMore());
        return CommonResponse.buildSuccess(result);
    }

    static List<CommunityPostVo> publicPosts(List<CommunityPostPO> posts, CommunityFollowService follows) {
        Map<Integer, SocialUserBO> authors = follows.authors(posts);
        List<CommunityPostVo> result = new ArrayList<>();
        for (CommunityPostPO post : posts) {
            CommunityPostVo view = CommunityPostVoConvertor.INSTANCE.toVO(post);
            SocialUserBO user = authors.get(post.getUserId());
            if (user != null) {
                CommunityAuthorVO author = new CommunityAuthorVO();
                author.setId(user.getId()); author.setNickname(user.getNickname()); author.setLogo(user.getLogo());
                view.setAuthor(author);
            }
            result.add(view);
        }
        return result;
    }
}
