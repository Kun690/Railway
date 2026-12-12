package com.life.bank.palm.dao.rail;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class StockDay {
    private LocalDate businessDay;
    private BigDecimal opening;
    private BigDecimal received;
    private BigDecimal issued;
    private BigDecimal transferIn;
    private BigDecimal transferOut;
    private int transfersIn;
    private int transfersOut;
}
