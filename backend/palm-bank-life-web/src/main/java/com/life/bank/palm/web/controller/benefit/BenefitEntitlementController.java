package com.life.bank.palm.web.controller.benefit;

import com.life.bank.palm.common.result.CommonResponse;
import com.life.bank.palm.service.benefit.BenefitClaimStatusService;
import com.life.bank.palm.service.benefit.BenefitEntitlementService;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import com.life.bank.palm.web.anotations.LoginRequired;
import com.life.bank.palm.web.controller.benefit.vo.BenefitClaimStatusVO;
import com.life.bank.palm.web.controller.benefit.vo.BenefitEntitlementSummaryVO;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import io.swagger.annotations.ApiParam;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("benefit")
@Api(tags = "AI 权益账户")
public class BenefitEntitlementController {

    private final BenefitClaimStatusService claimStatusService;
    private final BenefitEntitlementService entitlementService;

    public BenefitEntitlementController(BenefitClaimStatusService claimStatusService,
                                        BenefitEntitlementService entitlementService) {
        this.claimStatusService = claimStatusService;
        this.entitlementService = entitlementService;
    }

    @GetMapping("claims/{eventId}")
    @LoginRequired
    @ApiOperation("按事件查询领取状态")
    public CommonResponse<BenefitClaimStatusVO> getClaimStatus(
            @PathVariable @ApiParam("事件 ID") String eventId) {
        return CommonResponse.buildSuccess(BenefitClaimStatusVO.from(
                claimStatusService.getByEventId(eventId, RequestContextUtil.getCurrentUserId())));
    }

    @GetMapping("claims/activity/{activityId}")
    @LoginRequired
    @ApiOperation("按活动查询当前用户领取状态，尚未领取时 data 为 null")
    public CommonResponse<BenefitClaimStatusVO> getClaimStatusByActivity(
            @PathVariable @ApiParam("活动 ID") Long activityId) {
        return CommonResponse.buildSuccess(BenefitClaimStatusVO.from(
                claimStatusService.getByActivityId(activityId, RequestContextUtil.getCurrentUserId())));
    }

    @GetMapping("entitlements/me")
    @LoginRequired
    @ApiOperation("查询我的 AI 额度")
    public CommonResponse<BenefitEntitlementSummaryVO> getMyEntitlements() {
        return CommonResponse.buildSuccess(BenefitEntitlementSummaryVO.from(
                entitlementService.getMyEntitlements(RequestContextUtil.getCurrentUserId())));
    }
}
