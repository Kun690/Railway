package com.life.bank.palm.service.community.constant;

import com.life.bank.palm.dao.rail.RailCaseScope;
import java.time.LocalDate;
import java.time.temporal.WeekFields;
import java.util.Locale;

public final class HotPostCacheKeys {

    private static final String PREFIX = "community:post:hot:";

    private HotPostCacheKeys() {
    }

    public static String daily(LocalDate date) {
        return RailCaseScope.projectPrefix() + PREFIX + "daily:" + date.toString().replace("-", "");
    }

    public static String weekly(LocalDate date) {
        WeekFields fields = WeekFields.ISO;
        int year = date.get(fields.weekBasedYear());
        int week = date.get(fields.weekOfWeekBasedYear());
        return RailCaseScope.projectPrefix() + PREFIX + "weekly:" + String.format(Locale.ROOT, "%04dW%02d", year, week);
    }
}
