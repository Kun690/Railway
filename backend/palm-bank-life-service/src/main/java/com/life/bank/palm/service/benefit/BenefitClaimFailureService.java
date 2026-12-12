package com.life.bank.palm.service.benefit;

import com.life.bank.palm.dao.benefit.mapper.AiBenefitClaimMapper;
import com.life.bank.palm.dao.benefit.pojo.AiBenefitClaimPO;
import com.life.bank.palm.service.benefit.event.BenefitClaimEvent;
import com.life.bank.palm.service.rail.RailTrainingAccess;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;

@Service
public class BenefitClaimFailureService {

    private static final int CLAIM_SUCCESS = 1;

    @Autowired(required = false)
    private RailTrainingAccess rail;
    private final AiBenefitClaimMapper claimMapper;
    private final BenefitClaimIssuanceService issuanceService;

    public BenefitClaimFailureService(AiBenefitClaimMapper claimMapper,
                                      BenefitClaimIssuanceService issuanceService) {
        this.claimMapper = claimMapper;
        this.issuanceService = issuanceService;
    }

    /** DLT 处理独立事务，不受已经回滚的消费事务影响。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public boolean markFailed(BenefitClaimEvent event, String reason) {
        Date occurredAt = issuanceService.validateAndParseOccurredAt(event);
        AiBenefitClaimPO existing = claimMapper.selectByEventId(event.getEventId());
        if (existing != null && Integer.valueOf(2).equals(event.getSchemaVersion())
                && (!event.getUserId().equals(existing.getUserId()) || !event.getActivityId().equals(existing.getActivityId()))) {
            return false;
        }
        if (existing != null && Integer.valueOf(CLAIM_SUCCESS).equals(existing.getStatus())) {
            return false;
        }
        if (rail != null && !rail.holdsReservation(event)) return false;
        String abbreviatedReason = StringUtils.abbreviate(reason, 255);
        if (existing == null) {
            int inserted = claimMapper.insertIgnore(issuanceService.buildClaim(event, occurredAt,
                    BenefitClaimIssuanceService.failedStatus(), abbreviatedReason));
            if (inserted == 0 && Integer.valueOf(2).equals(event.getSchemaVersion())) return false;
        }
        claimMapper.updateStatusByEventId(event.getEventId(),
                BenefitClaimIssuanceService.failedStatus(), abbreviatedReason);
        return true;
    }
}
