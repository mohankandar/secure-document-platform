package com.securedoc.platform.domain.intake.migration;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * Task 0308 (design chat 12:32, Q4): how fast and when a migration work list is fetched. Every value can be set per list.
 *
 * @param atATime     at most this many contracts fetched at once (1 to 10; 2 by default)
 * @param windowStart start of the daily window in the entity's time zone (20:00 by default)
 * @param windowEnd   end of the daily window (06:00 by default); the same start and end mean all day
 * @param slowSeconds an answer slower than this counts as slow (1 to 300; 10 by default)
 */
public record MigrationListSettings(int atATime, LocalTime windowStart, LocalTime windowEnd, int slowSeconds) {

    public static final int MAX_AT_A_TIME = 10;
    public static final int MAX_SLOW_SECONDS = 300;
    public static final MigrationListSettings DEFAULT =
            new MigrationListSettings(2, LocalTime.of(20, 0), LocalTime.of(6, 0), 10);
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    public MigrationListSettings {
        if (atATime < 1 || atATime > MAX_AT_A_TIME) throw new IllegalArgumentException("atATime must be 1 to " + MAX_AT_A_TIME);
        if (slowSeconds < 1 || slowSeconds > MAX_SLOW_SECONDS) {
            throw new IllegalArgumentException("slowSeconds must be 1 to " + MAX_SLOW_SECONDS);
        }
        if (windowStart == null || windowEnd == null) throw new IllegalArgumentException("window start and end are required");
        windowStart = windowStart.withSecond(0).withNano(0);
        windowEnd = windowEnd.withSecond(0).withNano(0);
    }

    /** Whether a local time of day is inside the window; a window may run past midnight. */
    public boolean inWindow(LocalTime time) {
        if (windowStart.equals(windowEnd)) return true;
        if (windowStart.isBefore(windowEnd)) return !time.isBefore(windowStart) && time.isBefore(windowEnd);
        return !time.isBefore(windowStart) || time.isBefore(windowEnd);
    }

    public String windowStartText() { return windowStart.format(HH_MM); }

    public String windowEndText() { return windowEnd.format(HH_MM); }

    /** Reads HH:MM; anything else is refused (fail closed). */
    public static LocalTime time(String text, String name) {
        if (text == null || !text.strip().matches("\\d{2}:\\d{2}")) throw new IllegalArgumentException(name + " must be HH:MM");
        try {
            return LocalTime.parse(text.strip(), HH_MM);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(name + " must be HH:MM");
        }
    }
}
