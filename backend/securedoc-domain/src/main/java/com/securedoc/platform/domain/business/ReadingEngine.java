package com.securedoc.platform.domain.business;

/**
 * Task 0218 (owner 4 Dec 20:03): how an entity's pages are read into words with places, a Business Admin setting.
 * {@link #STANDARD} is LexaVault's own reading (Tesseract); {@link #PYTHON} asks the reading service beside the app
 * (docs/architecture/READING-SERVICE-CONTRACT.md) and reads a page the standard way when the service does not answer.
 * Only the reading for finding values follows this setting; the burn check and the final check always read standard.
 */
public enum ReadingEngine {
    STANDARD,
    PYTHON;

    /** The stored or sent name; anything else is refused (null keeps the caller's default). */
    public static ReadingEngine of(String name) {
        if (name == null) return null;
        for (ReadingEngine engine : values()) {
            if (engine.name().equalsIgnoreCase(name.strip())) return engine;
        }
        throw new IllegalArgumentException("Reading must be STANDARD or PYTHON");
    }
}
