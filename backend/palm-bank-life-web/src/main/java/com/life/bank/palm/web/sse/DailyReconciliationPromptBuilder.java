package com.life.bank.palm.web.sse;

import com.life.bank.palm.dao.trade.pojo.TradeRecordPO;
import com.life.bank.palm.service.trade.TradeBoardTaskService;
import com.life.bank.palm.service.trade.enums.TradeChannelEnum;
import com.life.bank.palm.service.trade.enums.TradeTypeEnum;
import com.life.bank.palm.web.sse.bo.DeepSeekRequest;

import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TimeZone;
import com.life.bank.palm.service.trade.TradeBoardSnapshot;

/**
 * 将数据库中的昨日交易流水转换成适合发送给大模型的对账提示词。
 *
 * 金额、笔数和净额都由后端确定性计算，大模型只负责解释结果。提示词中不包含
 * 用户 ID、银行卡号、交易备注等敏感信息。
 */
public final class DailyReconciliationPromptBuilder {

    private DailyReconciliationPromptBuilder() {
    }

    public static List<DeepSeekRequest.Message> build(Integer userId, TradeBoardTaskService.ReconciliationResult result) {
        if (userId == null) {
            throw new IllegalArgumentException("用户信息不存在");
        }
        if (result == null || result.yesterdayBeginAndEnd == null) {
            throw new IllegalArgumentException("对账数据不存在");
        }

        ReconciliationSummary summary = summarize(userId, result.recordPOS);
        String period = formatDate(result.yesterdayBeginAndEnd.getLeft())
                + " 至 " + formatDate(result.yesterdayBeginAndEnd.getMiddle());

        DeepSeekRequest.Message systemMessage = message(
                "system",
                "你是银行交易对账助手。金额、笔数和净额已经由后端程序计算完成，"
                        + "必须原样引用，禁止重新计算或编造交易。请使用简洁的中文 Markdown 输出："
                        + "先给出对账概览，再说明各渠道收支，最后给出风险提示。"
                        + "这些数据只来自银行内部流水，未与支付宝、微信等第三方账单交叉核对，"
                        + "因此不得声称已经完成第三方账实一致性核验。"
        );

        DeepSeekRequest.Message userMessage = message(
                "user",
                "请根据下面的后端计算结果生成昨日对账说明。\n\n"
                        + "统计区间：" + period + "\n"
                        + "有效流水：" + summary.validCount + " 笔\n"
                        + "异常流水：" + summary.invalidCount + " 笔\n"
                        + "总收入：" + formatAmount(summary.totalIncome) + " 元\n"
                        + "总支出：" + formatAmount(summary.totalExpense) + " 元\n"
                        + "净额（收入-支出）：" + formatAmount(summary.totalIncome.subtract(summary.totalExpense)) + " 元\n"
                        + "渠道明细：\n" + summary.channelDetails()
                        + "\n如果异常流水大于 0，请提醒用户人工检查原始流水；"
                        + "如果有效流水为 0，请明确说明该时段没有可核对的交易。"
        );

        List<DeepSeekRequest.Message> messages = new ArrayList<>();
        messages.add(systemMessage);
        messages.add(userMessage);
        return messages;
    }

    private static ReconciliationSummary summarize(Integer userId, List<TradeRecordPO> records) {
        ReconciliationSummary summary = new ReconciliationSummary();
        for (TradeChannelEnum channel : TradeChannelEnum.values()) {
            summary.channelStats.put(channel.getName(), new ChannelStat());
        }
        if (records == null) {
            return summary;
        }

        for (TradeRecordPO record : records) {
            if (record == null) {
                summary.invalidCount++;
                continue;
            }

            BigDecimal amount = parsePositiveAmount(record.getAmount());
            Direction direction = resolveDirection(userId, record);
            if (amount == null || direction == null) {
                summary.invalidCount++;
                continue;
            }

            String channelName = resolveChannelName(record.getTradeChannel());
            ChannelStat channelStat = summary.channelStats.get(channelName);
            if (channelStat == null) {
                channelStat = new ChannelStat();
                summary.channelStats.put(channelName, channelStat);
            }

            if (direction == Direction.INCOME) {
                summary.totalIncome = summary.totalIncome.add(amount);
                channelStat.income = channelStat.income.add(amount);
                channelStat.incomeCount++;
            } else {
                summary.totalExpense = summary.totalExpense.add(amount);
                channelStat.expense = channelStat.expense.add(amount);
                channelStat.expenseCount++;
            }
            summary.validCount++;
        }
        return summary;
    }

    private static Direction resolveDirection(Integer userId, TradeRecordPO record) {
        Integer tradeType = record.getTradeType();
        if (Objects.equals(tradeType, TradeTypeEnum.RECHARGE.getCode())) {
            return Objects.equals(userId, record.getPayeeUserId()) ? Direction.INCOME : null;
        }
        if (Objects.equals(tradeType, TradeTypeEnum.WITHDRAW.getCode())) {
            return Objects.equals(userId, record.getPayeeUserId()) ? Direction.EXPENSE : null;
        }
        if (Objects.equals(tradeType, TradeTypeEnum.TRADE.getCode())) {
            boolean isPayer = Objects.equals(userId, record.getPayUserId());
            boolean isPayee = Objects.equals(userId, record.getPayeeUserId());
            if (isPayer == isPayee) {
                return null;
            }
            return isPayer ? Direction.EXPENSE : Direction.INCOME;
        }
        return null;
    }

    private static BigDecimal parsePositiveAmount(String amount) {
        if (amount == null) {
            return null;
        }
        try {
            BigDecimal parsed = new BigDecimal(amount);
            return parsed.compareTo(BigDecimal.ZERO) > 0 ? parsed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String resolveChannelName(Integer channelCode) {
        for (TradeChannelEnum channel : TradeChannelEnum.values()) {
            if (Objects.equals(channel.getCode(), channelCode)) {
                return channel.getName();
            }
        }
        return channelCode == null ? "未知渠道" : "未知渠道(" + channelCode + ")";
    }

    private static String formatDate(Date date) {
        if (date == null) return "未知时间";
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        format.setTimeZone(TimeZone.getTimeZone(TradeBoardSnapshot.ZONE));
        return format.format(date);
    }

    private static String formatAmount(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) == 0) {
            return "0";
        }
        return amount.stripTrailingZeros().toPlainString();
    }

    public static List<DeepSeekRequest.Message> railway(Map<String,Object> facts) {
        Map<String,Object> summary = new LinkedHashMap<>();
        summary.put("业务日期",facts.get("date"));
        summary.put("统计时刻",facts.get("computedAt"));
        summary.put("项目编号",facts.get("project"));
        summary.put("授权标段编号",facts.get("sections"));
        summary.put("授权库位按规格和单位汇总",facts.get("stock"));
        summary.put("授权标段培训汇总",facts.get("training"));
        return java.util.Arrays.asList(message("system","请用中文解释铁路施工现场昨日台账。只使用给定汇总。区分实训报名、实训到场和日常出勤；说明调拨对授权库位合计的影响。列出待核出勤项。"),
                message("user",com.alibaba.fastjson.JSON.toJSONString(summary)));
    }

    private static DeepSeekRequest.Message message(String role, String content) {
        DeepSeekRequest.Message message = new DeepSeekRequest.Message();
        message.setRole(role);
        message.setContent(content);
        return message;
    }

    private enum Direction {
        INCOME,
        EXPENSE
    }

    private static class ChannelStat {
        private BigDecimal income = BigDecimal.ZERO;
        private BigDecimal expense = BigDecimal.ZERO;
        private int incomeCount;
        private int expenseCount;
    }

    private static class ReconciliationSummary {
        private final Map<String, ChannelStat> channelStats = new LinkedHashMap<>();
        private BigDecimal totalIncome = BigDecimal.ZERO;
        private BigDecimal totalExpense = BigDecimal.ZERO;
        private int validCount;
        private int invalidCount;

        private String channelDetails() {
            StringBuilder details = new StringBuilder();
            for (Map.Entry<String, ChannelStat> entry : channelStats.entrySet()) {
                ChannelStat stat = entry.getValue();
                details.append("- ").append(entry.getKey())
                        .append("：收入 ").append(formatAmount(stat.income)).append(" 元（")
                        .append(stat.incomeCount).append(" 笔），支出 ")
                        .append(formatAmount(stat.expense)).append(" 元（")
                        .append(stat.expenseCount).append(" 笔）\n");
            }
            return details.toString();
        }
    }
}
