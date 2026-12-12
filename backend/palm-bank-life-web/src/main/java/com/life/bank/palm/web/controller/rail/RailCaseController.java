package com.life.bank.palm.web.controller.rail;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.common.result.CommonResponse;
import com.life.bank.palm.dao.community.mapper.CommunityPostMapper;
import com.life.bank.palm.dao.community.pojo.CommunityPostPO;
import com.life.bank.palm.dao.rail.RailCaseScope;
import com.life.bank.palm.web.controller.comunity.CommunityController;
import com.life.bank.palm.web.controller.comunity.convertor.CommunityPostVoConvertor;
import com.life.bank.palm.web.controller.comunity.vo.CommunityPostVo;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@Profile("railway")
@RestController
@RequestMapping(RailCaseController.BASE)
@RequiredArgsConstructor
public class RailCaseController extends CommunityController {
    public static final String BASE = "/rail/projects/{project}/sections/{section}/community";
    private final CommunityPostMapper posts;

    private final RailResourceController resources;

    @GetMapping("post/{id}/attachment")
    public org.springframework.http.ResponseEntity<byte[]> attachment(@PathVariable long id,
            @RequestParam(defaultValue="false") boolean download) {
        CommunityPostPO post = posts.selectByPrimaryKey(id);
        if (post == null || post.getResourceId() == null) throw new CommonBizException("此案例没有可见附件");
        RailCaseScope scope = RailCaseScope.current();
        return resources.read(scope.getProject(), scope.getSection(), post.getResourceId(), download);
    }

    @GetMapping("post/{id}")
    public CommonResponse<CommunityPostVo> detail(@PathVariable long id) {
        CommunityPostPO post = posts.selectByPrimaryKey(id);
        if (post == null) throw new CommonBizException("案例不存在或已移出范围");
        return CommonResponse.buildSuccess(CommunityPostVoConvertor.INSTANCE.toVO(post));
    }

    @DeleteMapping("post/{id}")
    public CommonResponse<Boolean> withdraw(@PathVariable long id) {
        if (posts.withdrawCase(id, RailCaseScope.current().getActor()) != 1)
            throw new CommonBizException("无法撤回此案例");
        return CommonResponse.buildSuccess(true);
    }
}
