package com.securedoc.platform.application.reading;

/**
 * Task 0218 (owner 4 Dec 20:40): how pages are read into words for finding values. A platform setting for us
 * ({@code securedoc.reading.engine}, read at start-up), never a customer choice. {@link #STANDARD} is LexaVault's own
 * reading (Tesseract); {@link #PYTHON} asks the reading service beside the app
 * (docs/architecture/READING-SERVICE-CONTRACT.md) and reads a page the standard way when the service does not answer.
 * Only the reading for finding values follows it; the burn check and the final check always read standard.
 */
public enum ReadingEngine {
    STANDARD,
    PYTHON;

    /** The configured name; blank is STANDARD, anything else but the two is refused (the app does not start). */
    public static ReadingEngine of(String name) {
        if (name == null || name.isBlank()) return STANDARD;
        for (ReadingEngine engine : values()) {
            if (engine.name().equalsIgnoreCase(name.strip())) return engine;
        }
        throw new IllegalArgumentException("securedoc.reading.engine must be STANDARD or PYTHON");
    }
}
