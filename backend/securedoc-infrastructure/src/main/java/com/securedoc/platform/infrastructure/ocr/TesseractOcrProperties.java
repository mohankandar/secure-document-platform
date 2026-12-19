package com.securedoc.platform.infrastructure.ocr;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Local/on-prem OCR settings for the Tesseract CLI adapter. */
@ConfigurationProperties(prefix = "securedoc.ocr.tesseract")
public class TesseractOcrProperties {

    private String executable = "tesseract";
    private String language = "eng";
    private int pageSegmentationMode = 3;
    private int timeoutSeconds = 60;
    private int renderDpi = 220;
    private int minNativeCharacters = 32;
    private int sparseNativeImageCheckMaxCharacters = 400;
    private int sparseNativeImageCheckDpi = 72;
    private double sparseNativeImageDarkPixelRatio = 0.006;
    private double minimumPageConfidence = 0.55;
    /**
     * Whether a page scanned a quarter or half turn is read turned upright: the orientation is asked also when most
     * words read are taller than wide (a sideways page read as it lies gives confident junk), and the turned page is
     * what is read (default on). Off: the orientation is asked only under the minimum confidence, and the page as given is read.
     */
    private boolean pageTurn = true;
    private double blankPageDarkPixelRatio = 0.0015;

    public String getExecutable() {
        return executable;
    }

    public void setExecutable(String executable) {
        this.executable = executable;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public int getPageSegmentationMode() {
        return pageSegmentationMode;
    }

    public void setPageSegmentationMode(int pageSegmentationMode) {
        this.pageSegmentationMode = pageSegmentationMode;
    }

    public int getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public void setTimeoutSeconds(int timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }

    public int getRenderDpi() {
        return renderDpi;
    }

    public void setRenderDpi(int renderDpi) {
        this.renderDpi = renderDpi;
    }

    public int getMinNativeCharacters() {
        return minNativeCharacters;
    }

    public void setMinNativeCharacters(int minNativeCharacters) {
        this.minNativeCharacters = minNativeCharacters;
    }

    public int getSparseNativeImageCheckMaxCharacters() {
        return sparseNativeImageCheckMaxCharacters;
    }

    public void setSparseNativeImageCheckMaxCharacters(int sparseNativeImageCheckMaxCharacters) {
        this.sparseNativeImageCheckMaxCharacters = sparseNativeImageCheckMaxCharacters;
    }

    public int getSparseNativeImageCheckDpi() {
        return sparseNativeImageCheckDpi;
    }

    public void setSparseNativeImageCheckDpi(int sparseNativeImageCheckDpi) {
        this.sparseNativeImageCheckDpi = sparseNativeImageCheckDpi;
    }

    public double getSparseNativeImageDarkPixelRatio() {
        return sparseNativeImageDarkPixelRatio;
    }

    public void setSparseNativeImageDarkPixelRatio(double sparseNativeImageDarkPixelRatio) {
        this.sparseNativeImageDarkPixelRatio = sparseNativeImageDarkPixelRatio;
    }

    public double getMinimumPageConfidence() {
        return minimumPageConfidence;
    }

    public boolean isPageTurn() {
        return pageTurn;
    }

    public void setPageTurn(boolean pageTurn) {
        this.pageTurn = pageTurn;
    }

    public void setMinimumPageConfidence(double minimumPageConfidence) {
        this.minimumPageConfidence = minimumPageConfidence;
    }

    public double getBlankPageDarkPixelRatio() {
        return blankPageDarkPixelRatio;
    }

    public void setBlankPageDarkPixelRatio(double blankPageDarkPixelRatio) {
        this.blankPageDarkPixelRatio = blankPageDarkPixelRatio;
    }
}
