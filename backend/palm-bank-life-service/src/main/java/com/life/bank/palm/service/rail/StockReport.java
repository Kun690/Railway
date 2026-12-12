package com.life.bank.palm.service.rail;

import com.life.bank.palm.dao.rail.StockDay;
import com.life.bank.palm.service.trade.TradeBoardSnapshot;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

@Getter
public class StockReport {
    private final String refreshedAt;
    private final String unit;
    private final Point all = new Point("全期");
    private final List<Point> days;
    private final List<Point> months;

    public StockReport(String refreshedAt, String unit, List<StockDay> facts, LocalDate today, boolean project) {
        this.refreshedAt = refreshedAt;
        this.unit = unit;
        List<LocalDate> dates = TradeBoardSnapshot.lastSevenDays(today);
        List<YearMonth> periods = TradeBoardSnapshot.lastSevenMonths(today);
        Map<String,Point> daily = new LinkedHashMap<>();
        Map<String,Point> monthly = new LinkedHashMap<>();
        dates.forEach(d -> daily.put(d.toString(), new Point(d.toString())));
        periods.forEach(m -> monthly.put(m.toString(), new Point(m.toString())));
        BigDecimal beforeDay = BigDecimal.ZERO;
        BigDecimal beforeMonth = BigDecimal.ZERO;
        for (StockDay fact : facts) {
            LocalDate date = fact.getBusinessDay();
            if (date.isAfter(today)) continue;
            Point value = new Point(date.toString());
            value.received = fact.getReceived();
            value.issued = fact.getIssued();
            value.transfers = fact.getTransfersOut();
            if (!project) {
                value.received = value.received.add(fact.getTransferIn());
                value.issued = value.issued.add(fact.getTransferOut());
                value.transfers += fact.getTransfersIn();
            }
            value.balance = fact.getOpening().add(value.received).subtract(value.issued);
            all.add(value);
            if (date.isBefore(dates.get(0))) beforeDay = beforeDay.add(value.balance);
            else daily.get(date.toString()).add(value);
            YearMonth month = YearMonth.from(date);
            if (month.isBefore(periods.get(0))) beforeMonth = beforeMonth.add(value.balance);
            else monthly.get(month.toString()).add(value);
        }
        days = carry(daily, beforeDay);
        months = carry(monthly, beforeMonth);
    }

    private static List<Point> carry(Map<String,Point> periods, BigDecimal previous) {
        for (Point point : periods.values()) {
            point.balance = previous.add(point.balance);
            previous = point.balance;
        }
        return new ArrayList<>(periods.values());
    }

    public static class Point {
        private final String label;
        private BigDecimal received = BigDecimal.ZERO;
        private BigDecimal issued = BigDecimal.ZERO;
        private BigDecimal balance = BigDecimal.ZERO;
        private int transfers;

        Point(String label) { this.label = label; }
        void add(Point other) {
            received = received.add(other.received);
            issued = issued.add(other.issued);
            balance = balance.add(other.balance);
            transfers += other.transfers;
        }
        public String getLabel() { return label; }
        public String getReceived() { return received.setScale(2).toPlainString(); }
        public String getIssued() { return issued.setScale(2).toPlainString(); }
        public String getBalance() { return balance.setScale(2).toPlainString(); }
        public int getTransfers() { return transfers; }
    }
}
