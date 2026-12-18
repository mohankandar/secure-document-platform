package com.securedoc.platform.application.reading;

import com.securedoc.platform.application.port.out.PageReadingStampPort;

import java.util.Objects;

/**
 * Each page of the original read once and kept with the case ({@code securedoc.reading.saved.enabled}): where the
 * readings are kept and how a reading is stamped. A step given none reads the page itself, as before.
 */
public record SavedReadings(PageReadingFiles files, PageReadingStampPort stamps) {
    public SavedReadings {
        Objects.requireNonNull(files);
        Objects.requireNonNull(stamps);
    }
}
