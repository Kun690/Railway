package com.life.bank.palm.service.rail;

import com.life.bank.palm.dao.rail.*;
import com.life.bank.palm.dao.benefit.mapper.AiBenefitActivityMapper;
import com.life.bank.palm.dao.benefit.pojo.AiBenefitActivityPO;
import com.life.bank.palm.service.benefit.*;
import com.life.bank.palm.service.benefit.bo.BenefitClaimBO;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import static com.life.bank.palm.service.rail.RailTrainingAccess.require;

@Service
@Profile("railway")
@RequiredArgsConstructor
@Slf4j
public class RailTrainingService {
    private static final List<String> ROLES = Arrays.asList("MEMBER","MATERIAL_CLERK","TRAINING_ADMIN","SAFETY_DIRECTOR","SAFETY_OFFICER");
    private final RailTrainingAccess access;
    private final RailTrainingMapper mapper;
    private final BenefitActivityService activities;
    private final AiBenefitActivityMapper activityRows;
    private final BenefitClaimService claims;

    @Transactional
    public long create(int actor, int project, int section, RailActivity a) {
        boolean daily = "DAILY".equals(a.getKind());
        boolean office = "OFFICE".equals(a.getKind());
        require(daily || office || "PRACTICAL".equals(a.getKind()), "请选择活动类型");
        access.admin(actor, project, section, office);
        require(a.getActivityName() != null && !a.getActivityName().trim().isEmpty()
                && a.getActivityName().length() <= 128, "活动名称须为 1 至 128 字");
        require(a.getBeginTime() != null && a.getEndTime() != null && a.getEndTime().after(a.getBeginTime()),
                "请填写有效时间窗");
        require(a.getEligibleRole() == null || ROLES.contains(a.getEligibleRole()), "岗位不合法");
        if (daily) a.setCapacity(0);
        else require(a.getCapacity() != null && a.getCapacity() > 0, "份数须为正整数");
        if (office) {
            require(a.getQuotaAmount() != null && a.getQuotaAmount() > 0, "每份次数须为正整数");
            require(a.getExpireTime() == null || a.getExpireTime().after(a.getEndTime()), "次数有效期须晚于领取截止时间");
        } else {
            a.setQuotaAmount(daily ? 0 : 1);
            a.setExpireTime(null);
        }
        a.setProject(project);
        a.setSection(section);
        mapper.createActivity(a);
        mapper.configure(a, actor);
        if (!daily) preheatAfterCommit(a.getId());
        return a.getId();
    }

    private void preheatAfterCommit(long id) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try { activities.preheatActivity(id); }
                catch (RuntimeException e) { log.warn("活动 {} 等待定时预热", id, e); }
            }
        });
    }

    @Transactional
    public void update(int actor, int project, int section, long id, RailActivity changes) {
        RailActivity current = access.activity(actor,project,section,id);
        require(current.getSection() == section, "请在发布标段修改活动");
        access.admin(actor,project,section,"OFFICE".equals(current.getKind()));
        AiBenefitActivityPO row = activityRows.selectById(id);
        row.setActivityName(changes.getActivityName());
        row.setBeginTime(changes.getBeginTime());
        row.setEndTime(changes.getEndTime());
        row.setVersion(changes.getVersion());
        require(current.getExpireTime() == null || (changes.getEndTime() != null
                && current.getExpireTime().after(changes.getEndTime())), "截止时间须早于额度到期时间");
        if (!"DAILY".equals(current.getKind())) {
            require(Arrays.asList(1,2).contains(changes.getStatus()), "活动状态无效");
            row.setStatus(changes.getStatus());
        }
        activities.updateActivity(row);
        if (Integer.valueOf(1).equals(row.getStatus())) preheatAfterCommit(id);
    }

    public BenefitClaimBO claim(int actor, int project, int section, long id) {
        RailActivity a = access.activity(actor,project,section,id);
        Integer person = access.beneficiary(actor,project,section,a);
        return claims.claim(id,actor,event -> {
            event.setSchemaVersion(2);
            event.setProject(project);
            event.setSection(section);
            event.setActivityKind(a.getKind());
            event.setPersonId(person);
        });
    }

    public RailActivity trainingForAdmin(int actor, int project, int section, long id) {
        access.admin(actor,project,section,false);
        RailActivity a = access.activity(actor,project,section,id);
        require(!"OFFICE".equals(a.getKind()), "次数包没有培训名册");
        return a;
    }

    @Data
    public static class Attendance {
        private List<Integer> people;
        private LocalDate day;
        private String content;
        private String grade;
        private Integer resource;
    }

    @Transactional
    public void record(int actor, int project, int section, long id, Attendance input) {
        RailActivity a = trainingForAdmin(actor,project,section,id);
        require(input.getDay() != null && !input.getDay().isAfter(LocalDate.now(ZoneId.of("Asia/Shanghai"))),
                "培训日期须为今天或更早");
        require(input.getContent() != null && !input.getContent().trim().isEmpty() && input.getContent().length() <= 500
                && input.getGrade() != null && input.getGrade().length() <= 48, "请填写培训内容和有效的成绩");
        require(input.getResource() == null || mapper.visibleResource(project,input.getResource()) == 1, "资料不存在或无权取阅");
        require(input.getPeople() != null && !input.getPeople().isEmpty() && input.getPeople().size() <= 500
                && !input.getPeople().contains(null), "每次请选择 1 至 500 份人员档案");
        for (int person : new TreeSet<>(input.getPeople())) {
            require(mapper.attendance(a,person,input.getDay(),input.getContent(),input.getGrade(),input.getResource(),actor) > 0,
                    "人员超出本标段或尚无确认报名");
        }
    }
}
