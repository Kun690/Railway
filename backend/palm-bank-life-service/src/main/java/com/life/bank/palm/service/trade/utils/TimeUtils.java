package com.life.bank.palm.service.trade.utils;

import org.apache.commons.lang3.tuple.Triple;
import com.life.bank.palm.service.trade.TradeBoardSnapshot;
import org.joda.time.DateTime;
import org.joda.time.LocalDate;
import org.joda.time.Months;

import java.util.Date;
import java.time.Clock;
import java.time.Instant;

/**
 * 维护者：lkl
 * @createTime: 2024/07/23 19:38
 */
public class TimeUtils {


    public static Triple<Date, Date, Integer> getYesterdayBeginAndEnd() {
        return getYesterdayBeginAndEnd(Clock.systemUTC());
    }

    /** 对账与收支看板使用同一业务时区，包含昨日最后一毫秒。 */
    public static Triple<Date, Date, Integer> getYesterdayBeginAndEnd(Clock clock) {
        java.time.LocalDate yesterday = clock.instant().atZone(TradeBoardSnapshot.ZONE).toLocalDate().minusDays(1);
        Instant begin = yesterday.atStartOfDay(TradeBoardSnapshot.ZONE).toInstant();
        Instant end = yesterday.plusDays(1).atStartOfDay(TradeBoardSnapshot.ZONE).toInstant().minusMillis(1);
        int period = yesterday.getYear() * 10000 + yesterday.getMonthValue() * 100 + yesterday.getDayOfMonth();
        return Triple.of(Date.from(begin), Date.from(end), period);
    }

    public static Triple<Date, Date, Integer> getLastMonthBeginAndEnd() {
        // 获取当前时间
        DateTime now = new DateTime();

        // 计算上一个月的开始时间（上一个月的第一天）
        LocalDate firstDayOfLastMonth = now.minus(Months.ONE).withDayOfMonth(1).toLocalDate();
        DateTime lastMonthStart = new DateTime(firstDayOfLastMonth);

        // 计算上一个月的结束时间（上一个月的最后一天）
        LocalDate lastDayOfLastMonth = firstDayOfLastMonth.plusMonths(1).minusDays(1);
        DateTime lastMonthEnd = new DateTime(lastDayOfLastMonth);

        // 将Joda-Time的DateTime转换为java.util.Date
        Date lastMonthStartJavaUtilDate = new Date(lastMonthStart.getMillis());
        Date lastMonthEndJavaUtilDate = new Date(lastMonthEnd.getMillis());

        // 获取上一个月的月份数
        int lastMonthNumber = firstDayOfLastMonth.getMonthOfYear();

        // 创建Triple并设置上一个月的开始和结束时间以及月份数
        Triple<Date, Date, Integer> lastMonthTriple = Triple.of(lastMonthStartJavaUtilDate, lastMonthEndJavaUtilDate, lastMonthNumber);

        return lastMonthTriple;
    }
}
