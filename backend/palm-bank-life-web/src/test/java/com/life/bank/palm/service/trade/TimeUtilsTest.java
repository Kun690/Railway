package com.life.bank.palm.service.trade;

import com.life.bank.palm.service.trade.utils.TimeUtils;
import org.apache.commons.lang3.tuple.Triple;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TimeUtilsTest {
    @Test
    void shouldUseShanghaiDayAtUtcYearBoundary() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-31T16:30:00Z"), ZoneOffset.UTC);
        Triple<Date, Date, Integer> range = TimeUtils.getYesterdayBeginAndEnd(clock);
        assertEquals(20261231, range.getRight());
        assertEquals(Instant.parse("2026-12-30T16:00:00Z"), range.getLeft().toInstant());
        assertEquals(Instant.parse("2026-12-31T15:59:59.999Z"), range.getMiddle().toInstant());
    }

    @Test
    void shouldIncludeLeapDayAndIgnoreClockZone() {
        Clock clock = Clock.fixed(Instant.parse("2028-03-01T01:00:00Z"), ZoneOffset.ofHours(-8));
        Triple<Date, Date, Integer> range = TimeUtils.getYesterdayBeginAndEnd(clock);
        assertEquals(20280229, range.getRight());
        assertEquals(Instant.parse("2028-02-28T16:00:00Z"), range.getLeft().toInstant());
        assertEquals(Instant.parse("2028-02-29T15:59:59.999Z"), range.getMiddle().toInstant());
    }
}
