package com.life.bank.palm.service.rail;

import com.life.bank.palm.common.exception.CommonBizException;
import com.life.bank.palm.dao.rail.RailActivity;
import com.life.bank.palm.dao.rail.RailTrainingMapper;
import com.life.bank.palm.service.benefit.cache.BenefitClaimRedisClient;
import com.life.bank.palm.service.benefit.event.BenefitClaimEvent;
import com.life.bank.palm.service.benefit.event.BenefitEventFormatException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import java.util.Objects;

@Service
@Profile("railway")
@RequiredArgsConstructor
public class RailTrainingAccess {
    private final RailTrainingMapper mapper;
    private final BenefitClaimRedisClient reservations;

    public void scope(int actor, int project, int section) {
        require(mapper.eligible(actor, project, section, null) > 0, "无此标段的访问权限");
    }

    public void admin(int actor, int project, int section, boolean office) {
        boolean allowed = office
                ? mapper.eligible(actor, project, section, "SAFETY_DIRECTOR") > 0
                        || mapper.eligible(actor, project, section, "SAFETY_OFFICER") > 0
                : mapper.eligible(actor, project, section, "TRAINING_ADMIN") > 0;
        require(allowed, "当前岗位无此管理权限");
    }

    public RailActivity activity(int actor, int project, int section, long id) {
        scope(actor, project, section);
        RailActivity a = mapper.activity(id);
        require(a != null && a.getProject() == project && (a.getSection() == section || "OFFICE".equals(a.getKind())),
                "活动不存在或无权查看");
        return a;
    }

    public Integer beneficiary(int actor, int project, int section, RailActivity a) {
        require(!"DAILY".equals(a.getKind()) && mapper.eligible(actor, project, section, a.getEligibleRole()) > 0,
                "当前岗位不符合申请资格");
        if ("OFFICE".equals(a.getKind())) return null;
        Integer person = mapper.boundPerson(actor, project, section);
        require(person != null, "须绑定本标段有效的人员档案才能报名");
        return person;
    }

    public void validateEnvelope(BenefitClaimEvent e) {
        if (e.getProject() == null || e.getSection() == null || e.getProject() <= 0 || e.getSection() <= 0
                || !("PRACTICAL".equals(e.getActivityKind()) && e.getPersonId() != null && e.getPersonId() > 0
                || "OFFICE".equals(e.getActivityKind()) && e.getPersonId() == null)) {
            throw new BenefitEventFormatException("铁路申请的范围或受益人无效");
        }
    }

    public boolean holdsReservation(BenefitClaimEvent e) {
        return reservations.holdsReservation(e.getActivityId(),e.getUserId(),e.getEventId());
    }

    public RailActivity verify(BenefitClaimEvent e) {
        RailActivity a = activity(e.getUserId(), e.getProject(), e.getSection(), e.getActivityId());
        require(a.getKind().equals(e.getActivityKind()) && a.getQuotaAmount().equals(e.getQuotaAmount())
                && Objects.equals(beneficiary(e.getUserId(), e.getProject(), e.getSection(), a), e.getPersonId()),
                "活动类型、配额或报名资格已变更");
        java.time.Instant occurred = java.time.OffsetDateTime.parse(e.getOccurredAt()).toInstant();
        require(!occurred.isBefore(a.getBeginTime().toInstant()) && !occurred.isAfter(a.getEndTime().toInstant()),
                "申请时间超出活动窗口");
        require(holdsReservation(e), "原事件没有有效预占");
        return a;
    }

    public void bindPerson(BenefitClaimEvent e) {
        require(mapper.bindClaim(e.getEventId(), e.getPersonId()) == 1, "未能关联报名档案");
    }

    static void require(boolean condition, String message) {
        if (!condition) throw new CommonBizException(message);
    }
}
