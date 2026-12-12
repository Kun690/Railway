package com.life.bank.palm.service.trade;

import com.life.bank.palm.dao.trade.pojo.TradeBoardPO;
import com.life.bank.palm.dao.trade.pojo.TradeRecordPO;
import com.life.bank.palm.service.trade.enums.TradeChannelEnum;
import com.life.bank.palm.service.trade.enums.TradeTypeEnum;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TradeBoardSnapshotTest {
    private final Date now = time("2026-01-02T10:00:00+08:00");

    @Test
    void shouldMergeChannelsAndClassifyBothSidesWithoutMixingUsers() {
        TradeBoardSnapshot snapshot = TradeBoardSnapshot.build(7, Arrays.asList(
                record(TradeTypeEnum.RECHARGE, TradeChannelEnum.WEI_CHAT_PAY, -1, 7, "1.10", now),
                record(TradeTypeEnum.RECHARGE, TradeChannelEnum.ALI_PAY, -1, 7, "2.20", now),
                record(TradeTypeEnum.WITHDRAW, TradeChannelEnum.WEI_CHAT_PAY, -1, 7, "0.40", now),
                record(TradeTypeEnum.TRADE, TradeChannelEnum.PALM_BANK_PAY, 7, 8, "0.20", now),
                record(TradeTypeEnum.TRADE, TradeChannelEnum.PALM_BANK_PAY, 8, 7, "0.30", now),
                record(TradeTypeEnum.RECHARGE, TradeChannelEnum.WEI_CHAT_PAY, -1, 8, "500", now)
        ), now);
        assertEquals("3.60", snapshot.getSeries(1, 1).get(6).getAmount());
        assertEquals("0.60", snapshot.getSeries(2, 1).get(6).getAmount());
        assertEquals(new BigDecimal("3.60"), total(snapshot.getChannelTotals(1)));
        assertEquals(new BigDecimal("0.60"), total(snapshot.getChannelTotals(2)));
        assertEquals("3.60", snapshot.getTotal(1));
        assertEquals("0.60", snapshot.getTotal(2));
        assertEquals(90, snapshot.getRows().size());
        snapshot.getRows().forEach(row -> {
            assertEquals(Integer.valueOf(7), row.getUserId());
            assertEquals(now, row.getCreateTime());
            assertEquals(now, row.getUpdateTime());
        });
    }

    @Test
    void shouldKeepChronologicalFullDatesAcrossYearAndFillZeroPeriods() {
        TradeBoardSnapshot snapshot = TradeBoardSnapshot.build(7, Collections.singletonList(
                record(TradeTypeEnum.RECHARGE, TradeChannelEnum.ALI_PAY, -1, 7, "10.00",
                        time("2025-12-31T23:59:59+08:00"))), now);
        List<TradeBoardPO> days = snapshot.getSeries(1, 1);
        assertEquals(7, days.size());
        assertEquals(Integer.valueOf(20251227), days.get(0).getDatePosition());
        assertEquals(Integer.valueOf(20260102), days.get(6).getDatePosition());
        assertEquals("10.00", days.get(4).getAmount());
        assertEquals("0.00", days.get(6).getAmount());
        assertEquals("2025-12-31", TradeBoardSnapshot.periodLabel(days.get(4).getDatePosition()));
        assertEquals("2026-01", TradeBoardSnapshot.periodLabel(202601));
        assertEquals(7, snapshot.getSeries(1, 2).size());
    }

    @Test
    void shouldCountOlderTransactionsOnlyInAllTimeAndRejectInvalidOrFutureRows() {
        TradeRecordPO deleted = record(TradeTypeEnum.RECHARGE, TradeChannelEnum.ALI_PAY, -1, 7, "100", now);
        deleted.setIsDelete(1);
        TradeBoardSnapshot snapshot = TradeBoardSnapshot.build(7, Arrays.asList(
                record(TradeTypeEnum.RECHARGE, TradeChannelEnum.ALI_PAY, -1, 7, "5.00",
                        time("2024-01-02T10:00:00+08:00")),
                record(TradeTypeEnum.RECHARGE, TradeChannelEnum.ALI_PAY, -1, 7, "-10", now),
                record(TradeTypeEnum.TRADE, TradeChannelEnum.PALM_BANK_PAY, 7, 7, "50", now),
                record(TradeTypeEnum.RECHARGE, TradeChannelEnum.ALI_PAY, -1, 7, "bad", now),
                record(TradeTypeEnum.RECHARGE, TradeChannelEnum.ALI_PAY, -1, 7, "100",
                        time("2026-01-03T10:00:00+08:00")), deleted), now);
        assertEquals(new BigDecimal("5.00"), total(snapshot.getChannelTotals(1)));
        assertEquals(new BigDecimal("0.00"), total(snapshot.getSeries(1, 1)));
        assertEquals(new BigDecimal("0.00"), total(snapshot.getSeries(1, 2)));
    }

    private static BigDecimal total(List<TradeBoardPO> rows) {
        return rows.stream().map(row -> new BigDecimal(row.getAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
    private static Date time(String value) { return Date.from(OffsetDateTime.parse(value).toInstant()); }
    private static TradeRecordPO record(TradeTypeEnum type, TradeChannelEnum channel, int payer,
                                        int payee, String amount, Date time) {
        TradeRecordPO record = new TradeRecordPO();
        record.setTradeType(type.getCode()); record.setTradeChannel(channel.getCode());
        record.setPayUserId(payer); record.setPayeeUserId(payee); record.setAmount(amount);
        record.setTradeTime(time); record.setIsDelete(0);
        return record;
    }
}
