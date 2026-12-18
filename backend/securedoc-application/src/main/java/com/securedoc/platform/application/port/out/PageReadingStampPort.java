package com.securedoc.platform.application.port.out;

import com.securedoc.platform.application.reading.PageReading;

/** How a page just read on this thread was read: its reader, engine and version, resolution and modes. */
public interface PageReadingStampPort {

    PageReading.Stamp stampOf(TextExtractionPort.PageText page);
}
