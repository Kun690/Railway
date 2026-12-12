package com.life.bank.palm.web.controller.rail;


import com.life.bank.palm.common.result.CommonResponse;
import com.life.bank.palm.dao.rail.*;
import com.life.bank.palm.service.benefit.*;
import com.life.bank.palm.service.benefit.bo.BenefitClaimStatusBO;
import com.life.bank.palm.service.rail.*;
import com.life.bank.palm.service.user.utils.RequestContextUtil;
import com.life.bank.palm.web.anotations.LoginRequired;
import com.life.bank.palm.web.controller.benefit.vo.*;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@Profile("railway")
@RequestMapping("/rail/projects/{project}/sections/{section}/training")
@RequiredArgsConstructor
public class RailTrainingController {
    private final RailTrainingService service;
    private final RailTrainingAccess access;
    private final RailTrainingMapper mapper;
    private final RailRosterService roster;
    private final BenefitActivityService activities;
    private final BenefitEntitlementService entitlements;
    private final BenefitClaimStatusService statuses;

    private int actor() { return RequestContextUtil.getCurrentUserId(); }

    @LoginRequired @GetMapping("/activities")
    public CommonResponse<List<RailActivity>> list(@PathVariable int project,@PathVariable int section) {
        access.scope(actor(),project,section);
        return CommonResponse.buildSuccess(mapper.activities(project,section));
    }

    @LoginRequired @PostMapping("/activities")
    public CommonResponse<Long> create(@PathVariable int project,@PathVariable int section,@RequestBody RailActivity a) {
        return CommonResponse.buildSuccess(service.create(actor(),project,section,a));
    }

    @LoginRequired @PutMapping("/activities/{id}")
    public CommonResponse<Boolean> update(@PathVariable int project,@PathVariable int section,@PathVariable long id,
                                          @RequestBody RailActivity changes) {
        service.update(actor(),project,section,id,changes);
        return CommonResponse.buildSuccess(true);
    }

    @LoginRequired @GetMapping("/activities/{id}")
    public CommonResponse<BenefitActivityVO> detail(@PathVariable int project,@PathVariable int section,@PathVariable long id) {
        access.activity(actor(),project,section,id);
        return CommonResponse.buildSuccess(BenefitActivityVO.from(activities.getActivityDetail(id)));
    }

    @LoginRequired @PostMapping("/activities/{id}/claim")
    public CommonResponse<BenefitClaimVO> claim(@PathVariable int project,@PathVariable int section,@PathVariable long id) {
        return CommonResponse.buildSuccess(BenefitClaimVO.from(service.claim(actor(),project,section,id)));
    }

    @LoginRequired @GetMapping("/claims/activity/{id}")
    public CommonResponse<BenefitClaimStatusVO> recover(@PathVariable int project,@PathVariable int section,@PathVariable long id) {
        access.activity(actor(),project,section,id);
        return CommonResponse.buildSuccess(BenefitClaimStatusVO.from(statuses.getByActivityId(id,actor())));
    }

    @LoginRequired @GetMapping("/claims/{event}")
    public CommonResponse<BenefitClaimStatusVO> status(@PathVariable int project,@PathVariable int section,@PathVariable String event) {
        access.scope(actor(),project,section);
        BenefitClaimStatusBO status = statuses.getByEventId(event,actor());
        access.activity(actor(),project,section,status.getActivityId());
        return CommonResponse.buildSuccess(BenefitClaimStatusVO.from(status));
    }

    @LoginRequired @GetMapping("/entitlements/me")
    public CommonResponse<BenefitEntitlementSummaryVO> quota(@PathVariable int project,@PathVariable int section) {
        access.scope(actor(),project,section);
        return CommonResponse.buildSuccess(BenefitEntitlementSummaryVO.from(entitlements.getInProject(actor(),project)));
    }

    @LoginRequired @GetMapping("/activities/{id}/people")
    public CommonResponse<List<Map<String,Object>>> candidates(@PathVariable int project,@PathVariable int section,@PathVariable long id) {
        return CommonResponse.buildSuccess(mapper.candidates(service.trainingForAdmin(actor(),project,section,id)));
    }

    @LoginRequired @PostMapping("/activities/{id}/attendance")
    public CommonResponse<Boolean> record(@PathVariable int project,@PathVariable int section,@PathVariable long id,
                                          @RequestBody RailTrainingService.Attendance input) {
        service.record(actor(),project,section,id,input);
        return CommonResponse.buildSuccess(true);
    }

    @LoginRequired @GetMapping("/people/{id}")
    public CommonResponse<List<Map<String,Object>>> history(@PathVariable int project,@PathVariable int section,@PathVariable int id) {
        roster.person(project,section,id);
        return CommonResponse.buildSuccess(mapper.history(id,project));
    }
}
