package com.life.bank.palm.service.rail;

import lombok.Data;

@Data
public class StockCommand {
    private String token;
    private String kind;
    private Integer fromId;
    private Integer toId;
    private Integer specId;
    private String quantity;
    private String source;
    private String documentLine;
}
