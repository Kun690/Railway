package com.life.bank.palm.dao.rail;

import lombok.Data;

@Data
public class StockItem {
    private Integer id;
    private Integer projectId;
    private Integer sectionId;
    private Integer depotId;
    private Integer specId;
    private String depotName;
    private String specName;
    private String unit;
    private String quantity;
    private boolean writable;
    private boolean transferable;
}
