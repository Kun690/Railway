package com.life.bank.palm.dao.rail;

import lombok.Data;

@Data
public class StockMovement {
    private String requestNo;
    private String kind;
    private String source;
    private String documentLine;
    private String quantity;
    private String specName;
    private String unit;
    private String fromName;
    private String toName;
    private String actorName;
    private String businessTime;
    private Integer projectId;
    private Integer actorId;
    private Integer specId;
    private Integer fromId;
    private Integer toId;
}
