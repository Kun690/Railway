package com.life.bank.palm.web.controller.benefit;

import com.life.bank.palm.common.result.CommonResponse;
import com.life.bank.palm.service.benefit.BenefitActivityService;
import com.life.bank.palm.service.benefit.BenefitClaimService;
import com.life.bank.palm.service.benefit.bo.BenefitActivityBO;
import com.life.bank.palm.service.benefit.bo.BenefitClaimBO;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import com.life.bank.palm.web.anotations.LoginRequired;
import com.life.bank.palm.web.controller.benefit.vo.BenefitActivityVO;
import com.life.bank.palm.web.controller.benefit.vo.BenefitClaimVO;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import io.swagger.annotations.ApiParam;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("benefit/activities")
@Api(tags = "AI 权益活动")
public class BenefitActivityController {

    private final BenefitActivityService activityService;
    private final BenefitClaimService claimService;

    public BenefitActivityController(BenefitActivityService activityService,
                                     BenefitClaimService claimService) {
        this.activityService = activityService;
        this.claimService = claimService;
    }

    @GetMapping("{activityId}")
    @ApiOperation("查询活动详情")
    public CommonResponse<BenefitActivityVO> getActivity(
            @PathVariable @ApiParam("活动 ID") Long activityId) {
        BenefitActivityBO activity = activityService.getActivityDetail(activityId);
        return CommonResponse.buildSuccess(BenefitActivityVO.from(activity));
    }

    @PostMapping("{activityId}/claim")
    @LoginRequired
    @ApiOperation("领取限量 AI 权益")
    public CommonResponse<BenefitClaimVO> claim(
            @PathVariable @ApiParam("活动 ID") Long activityId) {
        BenefitClaimBO claim = claimService.claim(
                activityId, RequestContextUtil.getCurrentUserId());
        return CommonResponse.buildSuccess(BenefitClaimVO.from(claim));
    }
}
