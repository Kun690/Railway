package com.life.bank.palm.dao.community.pojo;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * Durable community heat change used to rebuild the Redis ranking.
 */
@Data
public class CommunityPostHeatEventPO implements Serializable {

    private Long id;
    private Long postId;
    private Integer eventType;
    private Integer eventDelta;
    private Date occurredAt;

    private static final long serialVersionUID = 1L;
}
