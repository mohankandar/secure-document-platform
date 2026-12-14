package com.securedoc.platform.api.notifications;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0154 (owner 30 Nov 2026): the daily summary at 8:00 in the entity's time zone, not before, once a day. */
class StuckSummaryTimeTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    @Test
    void notBeforeEightInTheEntitysZoneAndFromEightOn() {
        // 2026-12-01 07:59 in New York = 12:59 UTC; 08:00 = 13:00 UTC.
        assertEquals(Optional.empty(), StuckSummaryTime.dayKey(Instant.parse("2026-12-01T12:59:59Z"), NEW_YORK, 8));
        assertEquals(Optional.of("summary:2026-12-01"),
                StuckSummaryTime.dayKey(Instant.parse("2026-12-01T13:00:00Z"), NEW_YORK, 8));
        assertEquals(Optional.of("summary:2026-12-01"),
                StuckSummaryTime.dayKey(Instant.parse("2026-12-02T04:59:00Z"), NEW_YORK, 8), "late evening, same local day");
        assertEquals(Optional.empty(), StuckSummaryTime.dayKey(Instant.parse("2026-12-02T05:00:00Z"), NEW_YORK, 8),
                "after local midnight, before 8: nothing (yesterday's key ends silently)");
    }

    @Test
    void theSameInstantIsEightInOneZoneAndNotInAnother() {
        Instant at = Instant.parse("2026-12-01T08:30:00Z");
        assertEquals(Optional.of("summary:2026-12-01"), StuckSummaryTime.dayKey(at, ZoneId.of("UTC"), 8));
        assertEquals(Optional.empty(), StuckSummaryTime.dayKey(at, NEW_YORK, 8), "03:30 in New York");
    }

    @Test
    void oneKeyPerLocalDayWhenCheckedEveryMinuteForThreeDays() {
        Set<String> keys = new HashSet<>();
        Instant start = Instant.parse("2026-12-01T05:00:00Z"); // local midnight
        for (Instant t = start; t.isBefore(start.plus(Duration.ofDays(3))); t = t.plus(Duration.ofMinutes(1))) {
            StuckSummaryTime.dayKey(t, NEW_YORK, 8).ifPresent(keys::add);
        }
        assertEquals(Set.of("summary:2026-12-01", "summary:2026-12-02", "summary:2026-12-03"), keys);
    }

    @Test
    void aDaylightSavingDayStillStartsAtEightLocal() {
        // 8 Mar 2026: clocks go forward in New York; 08:00 EDT = 12:00 UTC.
        assertEquals(Optional.empty(), StuckSummaryTime.dayKey(Instant.parse("2026-03-08T11:59:00Z"), NEW_YORK, 8));
        assertEquals(Optional.of("summary:2026-03-08"),
                StuckSummaryTime.dayKey(Instant.parse("2026-03-08T12:00:00Z"), NEW_YORK, 8));
    }

    @Test
    void anotherHourCanBeSetAndOutOfRangeIsHeldToTheDay() {
        Instant sixThirty = Instant.parse("2026-12-01T11:30:00Z"); // 06:30 in New York
        assertTrue(StuckSummaryTime.dayKey(sixThirty, NEW_YORK, 6).isPresent());
        assertTrue(StuckSummaryTime.dayKey(sixThirty, NEW_YORK, 7).isEmpty());
        assertTrue(StuckSummaryTime.dayKey(Instant.parse("2026-12-02T04:59:00Z"), NEW_YORK, 99).isPresent(), "held to 23");
    }
}
