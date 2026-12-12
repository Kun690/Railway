package com.life.bank.palm.service.rail;

import com.life.bank.palm.dao.rail.StockDay;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StockReportTest {
    private static StockDay day(String date, String opening, String received, String issued, String in, String out) {
        StockDay row = new StockDay();
        row.setBusinessDay(LocalDate.parse(date));
        row.setOpening(new BigDecimal(opening));
        row.setReceived(new BigDecimal(received));
        row.setIssued(new BigDecimal(issued));
        row.setTransferIn(new BigDecimal(in));
        row.setTransferOut(new BigDecimal(out));
        row.setTransfersIn(row.getTransferIn().signum());
        row.setTransfersOut(row.getTransferOut().signum());
        return row;
    }

    @Test
    void stockCarriesOlderFactsIntoEmptyDaysAndMonthsAcrossJanuary() {
        List<StockDay> facts = Arrays.asList(day("2024-05-20","100","5","0","0","0"),
                day("2024-12-29","0","0","3","0","12.50"), day("2025-01-02","0","0","0","2","0"));
        StockReport board = new StockReport("2025-01-02 16:25:00","平方米",facts,LocalDate.of(2025,1,2),false);
        assertEquals(7,board.getDays().size());
        assertEquals("2024-12-27",board.getDays().get(0).getLabel());
        assertEquals("0.00",board.getDays().get(0).getReceived());
        assertEquals("105.00",board.getDays().get(0).getBalance());
        assertEquals("15.50",board.getDays().get(2).getIssued());
        assertEquals("89.50",board.getDays().get(5).getBalance());
        assertEquals("2025-01-02",board.getDays().get(6).getLabel());
        assertEquals("91.50",board.getDays().get(6).getBalance());
        assertEquals(7,board.getMonths().size());
        assertEquals("2024-07",board.getMonths().get(0).getLabel());
        assertEquals("105.00",board.getMonths().get(0).getBalance());
        assertEquals("2025-01",board.getMonths().get(6).getLabel());
        assertEquals("91.50",board.getAll().getBalance());
        assertEquals("7.00",board.getAll().getReceived());
        assertEquals(2,board.getAll().getTransfers());
    }

    @Test
    void projectCountsOneDocumentAndOnlyExternalChangesAffectItsTotal() {
        StockReport board = new StockReport("2025-01-02 12:00:00","平方米", Arrays.asList(
                day("2024-01-01","120","0","0","0","0"),
                day("2025-01-02","0","0","0","12.50","12.50")),LocalDate.of(2025,1,2),true);
        assertEquals("0.00",board.getAll().getReceived());
        assertEquals("0.00",board.getAll().getIssued());
        assertEquals("120.00",board.getAll().getBalance());
        assertEquals(1,board.getAll().getTransfers());
    }
}
