package com.life.bank.palm.service.benefit.event;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

@Data
@NoArgsConstructor
public class BenefitClaimEvent implements Serializable {

    public static final int CURRENT_SCHEMA_VERSION = 1;

    private Integer schemaVersion;
    private String eventId;
    private Long activityId;
    private Integer userId;
    private Integer quotaAmount;
    private String occurredAt;
    private String requestId;
    private Integer project;
    private Integer section;
    private String activityKind;
    private Integer personId;

    public BenefitClaimEvent(Integer schemaVersion, String eventId, Long activityId, Integer userId,
                             Integer quotaAmount, String occurredAt, String requestId) {
        this.schemaVersion = schemaVersion;
        this.eventId = eventId;
        this.activityId = activityId;
        this.userId = userId;
        this.quotaAmount = quotaAmount;
        this.occurredAt = occurredAt;
        this.requestId = requestId;
    }

    public static BenefitClaimEvent now(String eventId, Long activityId, Integer userId,
                                        Integer quotaAmount, String requestId) {
        return new BenefitClaimEvent(CURRENT_SCHEMA_VERSION, eventId, activityId, userId,
                quotaAmount, OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
                requestId);
    }

    private static final long serialVersionUID = 1L;
}
