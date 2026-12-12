package com.life.bank.palm.web.sse;

import com.life.bank.palm.dao.trade.pojo.TradeRecordPO;
import com.life.bank.palm.service.trade.TradeBoardTaskService;
import com.life.bank.palm.service.trade.enums.TradeChannelEnum;
import com.life.bank.palm.service.trade.enums.TradeTypeEnum;
import com.life.bank.palm.web.sse.bo.DeepSeekRequest;
import org.apache.commons.lang3.tuple.Triple;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DailyReconciliationPromptBuilderTest {

    @Test
    void shouldClassifyAndCalculateDailyTransactions() {
        Integer userId = 7;
        List<TradeRecordPO> records = Arrays.asList(
                record(TradeTypeEnum.RECHARGE, TradeChannelEnum.ALI_PAY, 1, userId, "100.50"),
                record(TradeTypeEnum.WITHDRAW, TradeChannelEnum.WEI_CHAT_PAY, 0, userId, "20"),
                record(TradeTypeEnum.TRADE, TradeChannelEnum.PALM_BANK_PAY, 8, userId, "30"),
                record(TradeTypeEnum.TRADE, TradeChannelEnum.PALM_BANK_PAY, userId, 8, "10.25"),
                record(TradeTypeEnum.RECHARGE, TradeChannelEnum.ALI_PAY, 1, userId, "-1")
        );
        TradeBoardTaskService.ReconciliationResult result = result(records);

        List<DeepSeekRequest.Message> messages = DailyReconciliationPromptBuilder.build(userId, result);

        assertEquals(2, messages.size());
        assertEquals("system", messages.get(0).getRole());
        assertEquals("user", messages.get(1).getRole());
        String prompt = messages.get(1).getContent();
        assertTrue(prompt.contains("有效流水：4 笔"));
        assertTrue(prompt.contains("异常流水：1 笔"));
        assertTrue(prompt.contains("总收入：130.5 元"));
        assertTrue(prompt.contains("总支出：30.25 元"));
        assertTrue(prompt.contains("净额（收入-支出）：100.25 元"));
        assertTrue(prompt.contains("支付宝：收入 100.5 元（1 笔），支出 0 元（0 笔）"));
        assertTrue(prompt.contains("微信：收入 0 元（0 笔），支出 20 元（1 笔）"));
        assertTrue(prompt.contains("云账户转账：收入 30 元（1 笔），支出 10.25 元（1 笔）"));
    }

    @Test
    void shouldNotPutSensitiveRecordFieldsIntoPrompt() {
        TradeRecordPO record = record(
                TradeTypeEnum.RECHARGE, TradeChannelEnum.ALI_PAY, 1, 7, "88");
        record.setPayAccount("secret-pay-account");
        record.setPayeeAccount("secret-payee-account");
        record.setRemark("secret-remark");

        String prompt = DailyReconciliationPromptBuilder.build(7, result(Collections.singletonList(record)))
                .get(1).getContent();

        assertFalse(prompt.contains("secret-pay-account"));
        assertFalse(prompt.contains("secret-payee-account"));
        assertFalse(prompt.contains("secret-remark"));
    }

    private TradeBoardTaskService.ReconciliationResult result(List<TradeRecordPO> records) {
        return new TradeBoardTaskService.ReconciliationResult(
                Triple.of(new Date(0), new Date(1000), 1),
                records
        );
    }

    private TradeRecordPO record(TradeTypeEnum tradeType,
                                 TradeChannelEnum channel,
                                 Integer payerId,
                                 Integer payeeId,
                                 String amount) {
        TradeRecordPO record = new TradeRecordPO();
        record.setTradeType(tradeType.getCode());
        record.setTradeChannel(channel.getCode());
        record.setPayUserId(payerId);
        record.setPayeeUserId(payeeId);
        record.setAmount(amount);
        return record;
    }
}
