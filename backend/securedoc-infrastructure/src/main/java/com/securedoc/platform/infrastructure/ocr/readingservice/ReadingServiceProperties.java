package com.securedoc.platform.infrastructure.ocr.readingservice;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Task 0218: where the reading service runs (docs/architecture/READING-SERVICE-CONTRACT.md). Blank url: there is none,
 * and with securedoc.reading.engine=PYTHON the app does not start (task 0270: no page is read the standard way instead).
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
    /**
     * Ask the service to read again, turned, any text printed sideways on the page (a card number up the margin comes
     * out of an upright reading as loose pieces no rule can see). Internal switch, on by default (M1 batch 3); named in
     * STARTUP_SETTINGS as readingTurnedText.
     */
    private boolean turnedText = true;
    /**
     * Task C1 (design chat 11 Dec 19:48, R4/R6): the reading engine every proof ran with, as the service's own
     * {@code --engine} names it ({@code doctr} or {@code tesseract-passthrough}). A page answered by another engine is not
     * read, the service counts as down for IT and the outage wait, and a service that already answers with another
     * engine stops the start (fail closed). Ours, never a customer setting; named on the start line as readingServiceEngine.
     */
    private String engine = "doctr";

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

    public String getEngine() {
        return engine;
    }

    public void setEngine(String engine) {
        this.engine = engine == null ? "" : engine.strip();
    }

    public boolean isCleanUp() {
        return cleanUp;
    }

    public void setCleanUp(boolean cleanUp) {
        this.cleanUp = cleanUp;
    }

    public boolean isTurnedText() {
        return turnedText;
    }

    public void setTurnedText(boolean turnedText) {
        this.turnedText = turnedText;
    }
}
