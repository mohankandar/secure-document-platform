package com.securedoc.platform.api.config;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Deployment-managed settings of the one AI connector (task 0139, owner Q1, Q15, Q18), prefix {@code securedoc.ai}.
 *
 * <p>One AI link ({@code base-url}) and the text model's name ({@code model}); the vision model is named in
 * {@code securedoc.ai.vision.model}, with an optional link of its own. They are set at install. The product names no
 * model: with no link or no model the app starts, the AI is "not configured", and the pages that need it go to a
 * person. Server tuning (context length, how long a model stays loaded) is the AI server's own setting.
 *
 * <p>Optional tenantProfiles override the link, model and limits per tenant without changing business redaction
 * policy. API keys are deployment secrets (typically environment-variable substitutions); they are never exposed by
 * Business Admin configuration or logs.
 */
public class AiRuntimeProperties {
    /** The OpenAI-compatible chat format; {@code heuristic} (rules only, no AI server) is for tests and tools. */
    public static final String CONNECTOR = "openai-compatible";
    public static final String HEURISTIC = "heuristic";

    private String provider = CONNECTOR;
    private String baseUrl = "";
    private String model = "";
    private String apiKey = "";
    private int timeoutSeconds = 60;
    private int parallelism = 2;
    private int pageMaxAttempts = 2;
    private long pageRetryBackoffMs = 500;
    /** Ask for the answer's JSON shape ({@code response_format} json_schema); off, plain JSON is asked for. */
    private boolean structuredOutput = true;
    /** Zero: the server's default. */
    private int maxOutputTokens = 0;
    /**
     * Task 0149: the standard {@code reasoning_effort} sent on every AI request (text, second check, summary, names, vision,
     * warm-up) when set; for example {@code none} turns a thinking model's thinking off on servers that support it. Empty:
     * nothing is sent.
     */
    private String reasoningEffort = "";

    public String getReasoningEffort() { return reasoningEffort; }
    public void setReasoningEffort(String reasoningEffort) { this.reasoningEffort = reasoningEffort == null ? "" : reasoningEffort.strip(); }
    private int pageBatchSize = 1;
    private int pageBatchMaxCharacters = 14000;
    private boolean requireTenantProfile = false;
    /** Task 0139 (owner Q15): the "local and pinned" start check, an install option, off by default. */
    private boolean pinEnabled = false;
    // Optional warm-up of the default text model at start (one one-word request per server). Tenant models stay lazy.
    private boolean warmupEnabled = false;
    private boolean warmupFailOnError = false;
    private int warmupTimeoutSeconds = 300;

    // Production server-pool routing. Disabled: one AI link. poolNodeUrls accepts comma-separated entries in either URL
    // or stableId=URL form.
    private boolean poolEnabled = false;
    private String poolNodeUrls = "";
    private int poolMaxConcurrentPerNode = 1;
    private int poolMaxNodeAttempts = 2;
    private long poolHealthProbeTimeoutMs = 1500;
    private long poolHealthCheckIntervalMs = 5000;
    private long poolCircuitOpenMs = 10000;
    private long poolQueueWaitMs = 5000;

    private boolean secondaryEnabled = false;
    private String secondaryProvider = CONNECTOR;
    private String secondaryBaseUrl = "";
    private String secondaryModel = "";
    private String secondaryApiKey = "";
    private int secondaryTimeoutSeconds = 60;

    private Map<String, TenantProfile> tenantProfiles = new LinkedHashMap<>();

    /** Rules only, no AI server. */
    public boolean isHeuristic() {
        return HEURISTIC.equalsIgnoreCase(String.valueOf(provider).trim());
    }

    /** An AI link and a text model are set (or the pool has nodes). */
    public boolean isConfigured() {
        if (isHeuristic()) return false;
        boolean link = poolEnabled ? poolNodeUrls != null && !poolNodeUrls.isBlank() : baseUrl != null && !baseUrl.isBlank();
        return link && model != null && !model.isBlank();
    }

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl == null ? "" : baseUrl.trim(); }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model == null ? "" : model.trim(); }
    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }
    public int getTimeoutSeconds() { return timeoutSeconds; }
    public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
    public int getParallelism() { return parallelism; }
    public void setParallelism(int parallelism) { this.parallelism = parallelism; }
    public int getPageMaxAttempts() { return pageMaxAttempts; }
    public void setPageMaxAttempts(int pageMaxAttempts) { this.pageMaxAttempts = pageMaxAttempts; }
    public long getPageRetryBackoffMs() { return pageRetryBackoffMs; }
    public void setPageRetryBackoffMs(long pageRetryBackoffMs) { this.pageRetryBackoffMs = pageRetryBackoffMs; }
    public boolean isStructuredOutput() { return structuredOutput; }
    public void setStructuredOutput(boolean structuredOutput) { this.structuredOutput = structuredOutput; }
    public int getMaxOutputTokens() { return maxOutputTokens; }
    public void setMaxOutputTokens(int maxOutputTokens) { this.maxOutputTokens = maxOutputTokens; }
    public int getPageBatchSize() { return pageBatchSize; }
    public void setPageBatchSize(int pageBatchSize) { this.pageBatchSize = pageBatchSize; }
    public int getPageBatchMaxCharacters() { return pageBatchMaxCharacters; }
    public void setPageBatchMaxCharacters(int pageBatchMaxCharacters) { this.pageBatchMaxCharacters = pageBatchMaxCharacters; }
    public boolean isRequireTenantProfile() { return requireTenantProfile; }
    public void setRequireTenantProfile(boolean requireTenantProfile) { this.requireTenantProfile = requireTenantProfile; }
    public boolean isPinEnabled() { return pinEnabled; }
    public void setPinEnabled(boolean pinEnabled) { this.pinEnabled = pinEnabled; }
    public boolean isWarmupEnabled() { return warmupEnabled; }
    public void setWarmupEnabled(boolean warmupEnabled) { this.warmupEnabled = warmupEnabled; }
    public boolean isWarmupFailOnError() { return warmupFailOnError; }
    public void setWarmupFailOnError(boolean warmupFailOnError) { this.warmupFailOnError = warmupFailOnError; }
    public int getWarmupTimeoutSeconds() { return warmupTimeoutSeconds; }
    public void setWarmupTimeoutSeconds(int warmupTimeoutSeconds) { this.warmupTimeoutSeconds = warmupTimeoutSeconds; }
    public boolean isPoolEnabled() { return poolEnabled; }
    public void setPoolEnabled(boolean poolEnabled) { this.poolEnabled = poolEnabled; }
    public String getPoolNodeUrls() { return poolNodeUrls; }
    public void setPoolNodeUrls(String poolNodeUrls) { this.poolNodeUrls = poolNodeUrls; }
    public int getPoolMaxConcurrentPerNode() { return poolMaxConcurrentPerNode; }
    public void setPoolMaxConcurrentPerNode(int poolMaxConcurrentPerNode) { this.poolMaxConcurrentPerNode = poolMaxConcurrentPerNode; }
    public int getPoolMaxNodeAttempts() { return poolMaxNodeAttempts; }
    public void setPoolMaxNodeAttempts(int poolMaxNodeAttempts) { this.poolMaxNodeAttempts = poolMaxNodeAttempts; }
    public long getPoolHealthProbeTimeoutMs() { return poolHealthProbeTimeoutMs; }
    public void setPoolHealthProbeTimeoutMs(long poolHealthProbeTimeoutMs) { this.poolHealthProbeTimeoutMs = poolHealthProbeTimeoutMs; }
    public long getPoolHealthCheckIntervalMs() { return poolHealthCheckIntervalMs; }
    public void setPoolHealthCheckIntervalMs(long poolHealthCheckIntervalMs) { this.poolHealthCheckIntervalMs = poolHealthCheckIntervalMs; }
    public long getPoolCircuitOpenMs() { return poolCircuitOpenMs; }
    public void setPoolCircuitOpenMs(long poolCircuitOpenMs) { this.poolCircuitOpenMs = poolCircuitOpenMs; }
    public long getPoolQueueWaitMs() { return poolQueueWaitMs; }
    public void setPoolQueueWaitMs(long poolQueueWaitMs) { this.poolQueueWaitMs = poolQueueWaitMs; }
    public boolean isSecondaryEnabled() { return secondaryEnabled; }
    public void setSecondaryEnabled(boolean secondaryEnabled) { this.secondaryEnabled = secondaryEnabled; }
    public String getSecondaryProvider() { return secondaryProvider; }
    public void setSecondaryProvider(String secondaryProvider) { this.secondaryProvider = secondaryProvider; }
    public String getSecondaryBaseUrl() { return secondaryBaseUrl; }
    public void setSecondaryBaseUrl(String secondaryBaseUrl) { this.secondaryBaseUrl = secondaryBaseUrl; }
    public String getSecondaryModel() { return secondaryModel; }
    public void setSecondaryModel(String secondaryModel) { this.secondaryModel = secondaryModel; }
    public String getSecondaryApiKey() { return secondaryApiKey; }
    public void setSecondaryApiKey(String secondaryApiKey) { this.secondaryApiKey = secondaryApiKey; }
    public int getSecondaryTimeoutSeconds() { return secondaryTimeoutSeconds; }
    public void setSecondaryTimeoutSeconds(int secondaryTimeoutSeconds) { this.secondaryTimeoutSeconds = secondaryTimeoutSeconds; }
    public Map<String, TenantProfile> getTenantProfiles() { return tenantProfiles; }
    public void setTenantProfiles(Map<String, TenantProfile> tenantProfiles) {
        this.tenantProfiles = tenantProfiles == null ? new LinkedHashMap<>() : new LinkedHashMap<>(tenantProfiles);
    }

    /** Optional deployment-managed per-tenant AI profile. No browser-managed secret storage. */
    public static class TenantProfile {
        private String provider;
        private String baseUrl;
        private String model;
        private String apiKey = "";
        private int timeoutSeconds;
        private int parallelism;
        private int pageMaxAttempts;
        private long pageRetryBackoffMs = -1L;
        private Boolean structuredOutput;
        private int maxOutputTokens = -1;
        private int pageBatchSize;
        private int pageBatchMaxCharacters;

        // Optional tenant-scoped server pool. Null/blank/zero values inherit the deployment default.
        private Boolean poolEnabled;
        private String poolNodeUrls;
        private int poolMaxConcurrentPerNode;
        private int poolMaxNodeAttempts;
        private long poolHealthProbeTimeoutMs = -1L;
        private long poolHealthCheckIntervalMs = -1L;
        private long poolCircuitOpenMs = -1L;
        private long poolQueueWaitMs = -1L;

        private boolean secondaryEnabled;
        private String secondaryProvider;
        private String secondaryBaseUrl;
        private String secondaryModel;
        private String secondaryApiKey = "";
        private int secondaryTimeoutSeconds;

        public String getProvider() { return provider; }
        public void setProvider(String provider) { this.provider = provider; }
        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey; }
        public int getTimeoutSeconds() { return timeoutSeconds; }
        public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
        public int getParallelism() { return parallelism; }
        public void setParallelism(int parallelism) { this.parallelism = parallelism; }
        public int getPageMaxAttempts() { return pageMaxAttempts; }
        public void setPageMaxAttempts(int pageMaxAttempts) { this.pageMaxAttempts = pageMaxAttempts; }
        public long getPageRetryBackoffMs() { return pageRetryBackoffMs; }
        public void setPageRetryBackoffMs(long pageRetryBackoffMs) { this.pageRetryBackoffMs = pageRetryBackoffMs; }
        public Boolean getStructuredOutput() { return structuredOutput; }
        public void setStructuredOutput(Boolean structuredOutput) { this.structuredOutput = structuredOutput; }
        public int getMaxOutputTokens() { return maxOutputTokens; }
        public void setMaxOutputTokens(int maxOutputTokens) { this.maxOutputTokens = maxOutputTokens; }
        public int getPageBatchSize() { return pageBatchSize; }
        public void setPageBatchSize(int pageBatchSize) { this.pageBatchSize = pageBatchSize; }
        public int getPageBatchMaxCharacters() { return pageBatchMaxCharacters; }
        public void setPageBatchMaxCharacters(int pageBatchMaxCharacters) { this.pageBatchMaxCharacters = pageBatchMaxCharacters; }
        public Boolean getPoolEnabled() { return poolEnabled; }
        public void setPoolEnabled(Boolean poolEnabled) { this.poolEnabled = poolEnabled; }
        public String getPoolNodeUrls() { return poolNodeUrls; }
        public void setPoolNodeUrls(String poolNodeUrls) { this.poolNodeUrls = poolNodeUrls; }
        public int getPoolMaxConcurrentPerNode() { return poolMaxConcurrentPerNode; }
        public void setPoolMaxConcurrentPerNode(int poolMaxConcurrentPerNode) { this.poolMaxConcurrentPerNode = poolMaxConcurrentPerNode; }
        public int getPoolMaxNodeAttempts() { return poolMaxNodeAttempts; }
        public void setPoolMaxNodeAttempts(int poolMaxNodeAttempts) { this.poolMaxNodeAttempts = poolMaxNodeAttempts; }
        public long getPoolHealthProbeTimeoutMs() { return poolHealthProbeTimeoutMs; }
        public void setPoolHealthProbeTimeoutMs(long poolHealthProbeTimeoutMs) { this.poolHealthProbeTimeoutMs = poolHealthProbeTimeoutMs; }
        public long getPoolHealthCheckIntervalMs() { return poolHealthCheckIntervalMs; }
        public void setPoolHealthCheckIntervalMs(long poolHealthCheckIntervalMs) { this.poolHealthCheckIntervalMs = poolHealthCheckIntervalMs; }
        public long getPoolCircuitOpenMs() { return poolCircuitOpenMs; }
        public void setPoolCircuitOpenMs(long poolCircuitOpenMs) { this.poolCircuitOpenMs = poolCircuitOpenMs; }
        public long getPoolQueueWaitMs() { return poolQueueWaitMs; }
        public void setPoolQueueWaitMs(long poolQueueWaitMs) { this.poolQueueWaitMs = poolQueueWaitMs; }
        public boolean isSecondaryEnabled() { return secondaryEnabled; }
        public void setSecondaryEnabled(boolean secondaryEnabled) { this.secondaryEnabled = secondaryEnabled; }
        public String getSecondaryProvider() { return secondaryProvider; }
        public void setSecondaryProvider(String secondaryProvider) { this.secondaryProvider = secondaryProvider; }
        public String getSecondaryBaseUrl() { return secondaryBaseUrl; }
        public void setSecondaryBaseUrl(String secondaryBaseUrl) { this.secondaryBaseUrl = secondaryBaseUrl; }
        public String getSecondaryModel() { return secondaryModel; }
        public void setSecondaryModel(String secondaryModel) { this.secondaryModel = secondaryModel; }
        public String getSecondaryApiKey() { return secondaryApiKey; }
        public void setSecondaryApiKey(String secondaryApiKey) { this.secondaryApiKey = secondaryApiKey; }
        public int getSecondaryTimeoutSeconds() { return secondaryTimeoutSeconds; }
        public void setSecondaryTimeoutSeconds(int secondaryTimeoutSeconds) { this.secondaryTimeoutSeconds = secondaryTimeoutSeconds; }
    }
}
