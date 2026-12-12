package com.life.bank.palm.service.trade;

import com.life.bank.palm.dao.trade.pojo.TradeBoardPO;
import com.life.bank.palm.dao.trade.pojo.TradeRecordPO;
import com.life.bank.palm.service.trade.enums.TradeChannelEnum;
import com.life.bank.palm.service.trade.enums.TradeTypeEnum;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** 可由事实流水重复构建的用户快照；日/月序列包含当前日/月，共七个完整日期标签。 */
public final class TradeBoardSnapshot {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final List<TradeBoardPO> rows;
    private final Date refreshedAt;

    private TradeBoardSnapshot(List<TradeBoardPO> rows, Date refreshedAt) {
        this.rows = rows;
        this.refreshedAt = refreshedAt;
    }

    public static TradeBoardSnapshot build(Integer userId, List<TradeRecordPO> records, Date refreshedAt) {
        LocalDate today = refreshedAt.toInstant().atZone(ZONE).toLocalDate();
        Map<Integer, Map<TradeChannelEnum, BigDecimal[]>> days = new LinkedHashMap<>();
        Map<Integer, Map<TradeChannelEnum, BigDecimal[]>> months = new LinkedHashMap<>();
        lastSevenDays(today).forEach(date -> days.put(dayKey(date), emptyTotals()));
        lastSevenMonths(today).forEach(month -> months.put(monthKey(month), emptyTotals()));
        Map<TradeChannelEnum, BigDecimal[]> all = emptyTotals();
        for (TradeRecordPO record : records) {
            if (record == null || record.getTradeTime() == null || record.getTradeTime().after(refreshedAt)
                    || (record.getIsDelete() != null && record.getIsDelete() != 0)) continue;
            int direction = direction(userId, record);
            TradeChannelEnum channel = channel(record.getTradeChannel());
            BigDecimal amount;
            try { amount = new BigDecimal(record.getAmount()); }
            catch (RuntimeException invalidAmount) { continue; }
            if (direction < 0 || channel == null || amount.signum() <= 0) continue;
            all.get(channel)[direction] = all.get(channel)[direction].add(amount);
            LocalDate date = record.getTradeTime().toInstant().atZone(ZONE).toLocalDate();
            add(days.get(dayKey(date)), channel, direction, amount);
            add(months.get(monthKey(YearMonth.from(date))), channel, direction, amount);
        }
        List<TradeBoardPO> rows = new ArrayList<>();
        days.forEach((period, totals) -> append(rows, userId, 1, period, totals, refreshedAt));
        months.forEach((period, totals) -> append(rows, userId, 2, period, totals, refreshedAt));
        append(rows, userId, 3, 0, all, refreshedAt);
        return new TradeBoardSnapshot(rows, refreshedAt);
    }

    public List<TradeBoardPO> getRows() { return rows; }
    public Date getRefreshedAt() { return refreshedAt; }

    public List<TradeBoardPO> getChannelTotals(int userTradeType) {
        return rows.stream().filter(row -> row.getDateType() == 3 && row.getUserTradeType() == userTradeType)
                .collect(Collectors.toList());
    }

    public String getTotal(int userTradeType) {
        return getChannelTotals(userTradeType).stream().map(row -> new BigDecimal(row.getAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2).toPlainString();
    }

    /** 先合并同一期间的各渠道，再取七期；不能把七条渠道记录当成七天。 */
    public List<TradeBoardPO> getSeries(int userTradeType, int dateType) {
        Map<Integer, TradeBoardPO> periods = new TreeMap<>();
        for (TradeBoardPO row : rows) {
            if (row.getUserTradeType() != userTradeType || row.getDateType() != dateType) continue;
            TradeBoardPO period = periods.get(row.getDatePosition());
            if (period == null) {
                period = row(row.getUserId(), dateType, row.getDatePosition(), userTradeType,
                        "全部渠道", BigDecimal.ZERO, refreshedAt);
                periods.put(row.getDatePosition(), period);
            }
            period.setAmount(new BigDecimal(period.getAmount()).add(new BigDecimal(row.getAmount()))
                    .setScale(2).toPlainString());
        }
        return new ArrayList<>(periods.values());
    }

    public static String periodLabel(Integer position) {
        if (position == null || position == 0) return "全部交易";
        String text = String.valueOf(position);
        return text.length() == 8 ? text.substring(0, 4) + "-" + text.substring(4, 6) + "-" + text.substring(6)
                : text.substring(0, 4) + "-" + text.substring(4);
    }

    public static List<LocalDate> lastSevenDays(LocalDate today) {
        List<LocalDate> dates = new ArrayList<>(7);
        for (int offset = 6; offset >= 0; offset--) dates.add(today.minusDays(offset));
        return dates;
    }

    public static List<YearMonth> lastSevenMonths(LocalDate today) {
        List<YearMonth> months = new ArrayList<>(7);
        for (int offset = 6; offset >= 0; offset--) months.add(YearMonth.from(today).minusMonths(offset));
        return months;
    }

    private static int dayKey(LocalDate date) {
        return Integer.parseInt(date.format(DateTimeFormatter.BASIC_ISO_DATE));
    }
    private static int monthKey(YearMonth month) { return month.getYear() * 100 + month.getMonthValue(); }
    private static Map<TradeChannelEnum, BigDecimal[]> emptyTotals() {
        Map<TradeChannelEnum, BigDecimal[]> totals = new EnumMap<>(TradeChannelEnum.class);
        for (TradeChannelEnum channel : TradeChannelEnum.values())
            totals.put(channel, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
        return totals;
    }
    private static void add(Map<TradeChannelEnum, BigDecimal[]> totals, TradeChannelEnum channel,
                            int direction, BigDecimal amount) {
        if (totals != null) totals.get(channel)[direction] = totals.get(channel)[direction].add(amount);
    }
    private static TradeChannelEnum channel(Integer code) {
        for (TradeChannelEnum channel : TradeChannelEnum.values())
            if (Objects.equals(code, channel.getCode())) return channel;
        return null;
    }
    private static int direction(Integer userId, TradeRecordPO record) {
        if (Objects.equals(record.getTradeType(), TradeTypeEnum.RECHARGE.getCode()))
            return Objects.equals(userId, record.getPayeeUserId()) ? 0 : -1;
        if (Objects.equals(record.getTradeType(), TradeTypeEnum.WITHDRAW.getCode()))
            return Objects.equals(userId, record.getPayeeUserId()) ? 1 : -1;
        if (Objects.equals(record.getTradeType(), TradeTypeEnum.TRADE.getCode())) {
            if (Objects.equals(record.getPayUserId(), record.getPayeeUserId())) return -1;
            if (Objects.equals(userId, record.getPayUserId())) return 1;
            if (Objects.equals(userId, record.getPayeeUserId())) return 0;
        }
        return -1;
    }
    private static void append(List<TradeBoardPO> rows, Integer userId, int type, int period,
                               Map<TradeChannelEnum, BigDecimal[]> totals, Date time) {
        totals.forEach((channel, values) -> {
            rows.add(row(userId, type, period, 1, channel.getName(), values[0], time));
            rows.add(row(userId, type, period, 2, channel.getName(), values[1], time));
        });
    }
    private static TradeBoardPO row(Integer userId, int dateType, int period, int direction,
                                    String channel, BigDecimal amount, Date time) {
        TradeBoardPO row = new TradeBoardPO();
        row.setUserId(userId);
        row.setUserTradeType(direction);
        row.setDateType(dateType);
        row.setDatePosition(period);
        row.setTradeChannelName(channel);
        row.setAmount(amount.setScale(2).toPlainString());
        row.setCreateTime(time);
        row.setUpdateTime(time);
        return row;
    }
}
