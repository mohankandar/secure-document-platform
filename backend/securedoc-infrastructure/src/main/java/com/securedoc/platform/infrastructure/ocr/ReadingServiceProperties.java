package com.securedoc.platform.infrastructure.ocr;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Task 0218: where the reading service runs (docs/architecture/READING-SERVICE-CONTRACT.md). Blank url: there is none,
 * and with securedoc.reading.engine=PYTHON every page is read the standard way (each logs READING_FALLBACK NOT_CONFIGURED).
 * Waiting for an answer is limited by the standard reading's own timeout ({@code securedoc.ocr.tesseract.timeout-seconds}).
 */
@ConfigurationProperties(prefix = "securedoc.reading.python")
public class ReadingServiceProperties {

    private String url = "";
    private int connectTimeoutMs = 2000;
    /**
     * Task 0266 (owner 6 Dec 19:14 and 23:19): ask the service to clean each page image before reading it (deskew,
     * perspective, contrast, watermark, despeckle; boxes come back on the page sent). Internal switch, off by default
     * until the measurements choose; named in STARTUP_SETTINGS as readingCleanUp.
     */
    private boolean cleanUp = false;

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url == null ? "" : url.strip();
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public boolean isCleanUp() {
        return cleanUp;
    }

    public void setCleanUp(boolean cleanUp) {
        this.cleanUp = cleanUp;
    }
}
