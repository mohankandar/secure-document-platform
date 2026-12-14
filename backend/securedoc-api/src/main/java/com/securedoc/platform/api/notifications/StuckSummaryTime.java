package com.securedoc.platform.api.notifications;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;

/**
 * Task 0154 (owner 30 Nov 2026): the daily "Stuck cases" summary goes to IT once a day at a set hour in the entity's time
 * zone (default 08:00; else the server's zone). The library times a condition only by "after X, then every Y", so the
 * summary is reported under a key of the local day, and only from the set hour: one message per local day, with no drift
 * and right across daylight-saving changes. Yesterday's key is no longer reported and ends without a message.
 */
final class StuckSummaryTime {
    /** The threshold that holds the hour (0-23) in the notification settings. */
    static final String HOUR = "summaryHour";
    static final long DEFAULT_HOUR = 8;

    private StuckSummaryTime() {
    }

    /** The key of today's summary once the set hour has come in the zone, else empty. */
    static Optional<String> dayKey(Instant now, ZoneId zone, long hour) {
        int h = (int) Math.max(0, Math.min(23, hour));
        ZonedDateTime local = now.atZone(zone);
        LocalDate day = local.toLocalDate();
        if (local.isBefore(day.atTime(h, 0).atZone(zone))) return Optional.empty();
        return Optional.of("summary:" + day);
    }
}
