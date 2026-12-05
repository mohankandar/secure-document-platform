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
}
