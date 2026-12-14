package com.securedoc.platform.ai.analysis;

import com.securedoc.platform.application.debug.DebugTrace;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
import com.securedoc.platform.application.observability.StructuredLogContext;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Task 0139 (owner Q1, Q15, Q18): the one AI connector. It speaks the OpenAI-compatible chat format
 * ({@code POST {link}/v1/chat/completions}), which local servers and hosted gateways both offer; the product names no
 * model and has no model- or server-specific code.
 *
 * <p>What it keeps from the earlier local adapter: bounded page batching (fewer calls), an answer schema
 * ({@code response_format} json_schema) so the answer has a fixed shape, retries per batch, and splitting a batch into
 * single pages when its answer cannot be read. Every answer is still checked by {@link SensitiveContentResponseParser};
 * an answer of the wrong shape is {@link TechnicalFailureCode#AI_INVALID_RESPONSE}, and the detection service then
 * sends the page to a person.
 *
 * <p>Server tuning (how long a model stays loaded, its context length) belongs to the AI server's own settings, not to
 * the request.
 */
public final class OpenAiCompatibleSensitiveContentAnalysisAdapter implements SensitiveContentAnalysisPort {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleSensitiveContentAnalysisAdapter.class);
    public static final String VERSION = "1.5.0"; // 1.5.0: task 0140 (the page is untrusted data); 1.4.0: task 0103
    /** Recorded with the findings and in the logs: the connector, never a product or a model family. */
    static final String PROVIDER = "ai";
    private static final int MAX_BATCH_SIZE = 8;

    private final URI chatEndpoint;
    private final String model;
    private final String apiKey;
    private final Duration timeout;
    private final int configuredParallelism;
    private final int pageMaxAttempts;
    private final Duration pageRetryBackoff;
    private final boolean structuredOutput;
    private final int maxOutputTokens;
    /**
     * Task 0149: the standard {@code reasoning_effort} sent on every request when set (for example {@code none}: a model that
     * thinks before it answers does not, on servers that support turning it off); empty: nothing is sent.
     */
    private volatile String reasoningEffort = "";
    private final int pageBatchSize;
    private final int pageBatchMaxCharacters;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final SensitiveContentPromptBuilder promptBuilder;
    private final SensitiveContentResponseParser responseParser;

    public OpenAiCompatibleSensitiveContentAnalysisAdapter(String baseUrl, String model, Duration timeout) {
        this(baseUrl, model, "", timeout, 2, 2, Duration.ofMillis(500));
    }

    public OpenAiCompatibleSensitiveContentAnalysisAdapter(String baseUrl,
                                                            String model,
                                                            String apiKey,
                                                            Duration timeout,
                                                            int parallelism,
                                                            int pageMaxAttempts,
                                                            Duration pageRetryBackoff) {
        this(baseUrl, model, apiKey, timeout, parallelism, pageMaxAttempts, pageRetryBackoff, true, 0, 1, 14_000);
    }

    public OpenAiCompatibleSensitiveContentAnalysisAdapter(String baseUrl,
                                                            String model,
                                                            String apiKey,
                                                            Duration timeout,
                                                            int parallelism,
                                                            int pageMaxAttempts,
                                                            Duration pageRetryBackoff,
                                                            boolean structuredOutput,
                                                            int maxOutputTokens,
                                                            int pageBatchSize,
                                                            int pageBatchMaxCharacters) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("AI link must not be blank");
        }
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("AI text model must not be blank");
        }
        if (parallelism < 1 || parallelism > 16) {
            throw new IllegalArgumentException("AI parallelism must be between 1 and 16");
        }
        if (pageMaxAttempts < 1 || pageMaxAttempts > 5) {
            throw new IllegalArgumentException("AI pageMaxAttempts must be between 1 and 5");
        }
        if (pageBatchSize < 1 || pageBatchSize > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("AI pageBatchSize must be between 1 and " + MAX_BATCH_SIZE);
        }
        if (pageBatchMaxCharacters < 1_000 || pageBatchMaxCharacters > 200_000) {
            throw new IllegalArgumentException("AI pageBatchMaxCharacters must be between 1000 and 200000");
        }
        if (maxOutputTokens < 0) {
            throw new IllegalArgumentException("AI max output tokens must be zero (server default) or positive");
        }
        this.chatEndpoint = resolveChatEndpoint(baseUrl);
        this.model = model.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.timeout = timeout == null ? Duration.ofSeconds(60) : timeout;
        this.configuredParallelism = parallelism;
        this.pageMaxAttempts = pageMaxAttempts;
        this.pageRetryBackoff = pageRetryBackoff == null ? Duration.ZERO : pageRetryBackoff;
        this.structuredOutput = structuredOutput;
        this.maxOutputTokens = maxOutputTokens;
        this.pageBatchSize = pageBatchSize;
        this.pageBatchMaxCharacters = pageBatchMaxCharacters;
        this.httpClient = HttpClient.newBuilder().connectTimeout(this.timeout).build();
        this.objectMapper = JsonMapper.builderWithJackson2Defaults().build();
        this.promptBuilder = new SensitiveContentPromptBuilder();
        this.responseParser = new SensitiveContentResponseParser(this.objectMapper);
    }

    /** Task 0149: see {@link #reasoningEffort}; blank means nothing is sent. */
    public OpenAiCompatibleSensitiveContentAnalysisAdapter withReasoningEffort(String effort) {
        this.reasoningEffort = effort == null ? "" : effort.strip();
        return this;
    }

    /** Task 0149: the value sent, or empty. */
    public String reasoningEffort() {
        return reasoningEffort;
    }

    @Override
    public boolean mayCoverSeveralPages(com.securedoc.platform.domain.identity.TenantId tenantId) {
        return pageBatchSize > 1;
    }

    @Override
    public AnalysisOutput analyze(AnalysisRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        List<PageContent> nonBlankPages = request.pages().stream()
                .filter(page -> !page.text().isBlank())
                .toList();
        if (nonBlankPages.isEmpty()) {
            return new AnalysisOutput(List.of());
        }

        List<List<PageContent>> batches = switch (request.policy().ask()) {
            case SECOND_CHECK, SUMMARY -> nonBlankPages.stream().map(List::of).toList();
            case KNOWN_NAMES -> inTens(nonBlankPages);
            case KINDS -> buildBatches(nonBlankPages);
        };
        int parallelism = Math.min(configuredParallelism, batches.size());
        AtomicInteger pageRetryCount = new AtomicInteger();
        AtomicInteger providerCallCount = new AtomicInteger();
        List<Prompt> prompts = prompts(request.policy());
        long startedNanos = System.nanoTime();

        StructuredLogContext.info(log, "AI_ANALYSIS_STARTED", Map.ofEntries(
                Map.entry("provider", PROVIDER),
                Map.entry("model", model),
                Map.entry("pageCount", nonBlankPages.size()),
                Map.entry("batchCount", batches.size()),
                Map.entry("maxAttempts", pageMaxAttempts),
                Map.entry("parallelism", parallelism),
                Map.entry("pageBatchSize", pageBatchSize),
                Map.entry("pageBatchMaxCharacters", pageBatchMaxCharacters)),
                "AI analysis started");

        ExecutorService executor = Executors.newFixedThreadPool(parallelism);
        try {
            List<Future<BatchAnalysisResult>> futures = new ArrayList<>(batches.size() * prompts.size());
            for (Prompt prompt : prompts) {
                for (List<PageContent> batch : batches) {
                    // Task 0181: the development debug trace (local only) follows the work to the pool's thread.
                    futures.add(executor.submit(DebugTrace.carry(StructuredLogContext.wrap(() -> analyzeBatchWithRetry(
                            batch, pageRetryCount, providerCallCount, prompt)))));
                }
            }

            List<DiscoveredSensitiveContent> discoveries = new ArrayList<>();
            Usage aggregate = new Usage();
            for (Future<BatchAnalysisResult> future : futures) {
                try {
                    BatchAnalysisResult result = future.get();
                    discoveries.addAll(result.findings());
                    aggregate.add(result.usage());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("AI analysis was interrupted", e);
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause();
                    if (cause instanceof RuntimeException runtimeException) {
                        throw runtimeException;
                    }
                    throw new IllegalStateException("AI batch analysis failed", cause);
                }
            }

            StructuredLogContext.info(log, "AI_ANALYSIS_COMPLETED", Map.ofEntries(
                    Map.entry("provider", PROVIDER),
                    Map.entry("model", model),
                    Map.entry("pageCount", nonBlankPages.size()),
                    Map.entry("batchCount", batches.size()),
                    Map.entry("providerCalls", providerCallCount.get()),
                    Map.entry("findingCount", discoveries.size()),
                    Map.entry("pageRetries", pageRetryCount.get()),
                    Map.entry("parallelism", parallelism),
                    Map.entry("pageBatchSize", pageBatchSize),
                    Map.entry("pageBatchMaxCharacters", pageBatchMaxCharacters),
                    Map.entry("promptTokens", aggregate.promptTokens()),
                    Map.entry("outputTokens", aggregate.completionTokens()),
                    Map.entry("durationMs", elapsedMillis(startedNanos))), "AI analysis completed");
            // The chat format states no model digest; the model name and the prompt version are recorded.
            return new AnalysisOutput(discoveries, prompts.stream().map(p -> com.securedoc.platform.domain.finding.AiModel.of(
                    model, "text-" + p.version(), null)).toList());
        } catch (RuntimeException e) {
            String reason = e instanceof TechnicalDependencyException technical
                    ? technical.failureCode().name()
                    : e.getClass().getSimpleName();
            int attempts = e instanceof TechnicalDependencyException technical
                    ? technical.attempts()
                    : 1;
            StructuredLogContext.warn(log, "AI_ANALYSIS_FAILED", Map.ofEntries(
                    Map.entry("provider", PROVIDER),
                    Map.entry("model", model),
                    Map.entry("pageCount", nonBlankPages.size()),
                    Map.entry("batchCount", batches.size()),
                    Map.entry("providerCalls", providerCallCount.get()),
                    Map.entry("reasonCode", reason),
                    Map.entry("attempt", attempts),
                    Map.entry("pageRetries", pageRetryCount.get()),
                    Map.entry("parallelism", parallelism),
                    Map.entry("pageBatchSize", pageBatchSize),
                    Map.entry("pageBatchMaxCharacters", pageBatchMaxCharacters),
                    Map.entry("durationMs", elapsedMillis(startedNanos))), "AI analysis failed");
            throw e;
        } finally {
            executor.shutdownNow();
        }
    }

    private List<List<PageContent>> buildBatches(List<PageContent> pages) {
        List<List<PageContent>> batches = new ArrayList<>();
        List<PageContent> current = new ArrayList<>();
        int chars = 0;
        for (PageContent page : pages) {
            int nextChars = page.text().length();
            if (!current.isEmpty() && (current.size() >= pageBatchSize || chars + nextChars > pageBatchMaxCharacters)) {
                batches.add(List.copyOf(current));
                current.clear();
                chars = 0;
            }
            current.add(page);
            chars += nextChars;
        }
        if (!current.isEmpty()) {
            batches.add(List.copyOf(current));
        }
        return batches;
    }

    /**
     * Retries only the affected page batch; successful batches are not replayed.
     *
     * <p>If a multi-page batch repeatedly returns an unusable answer, the batch is split into individual page requests
     * as a final bounded recovery step. This keeps the recovery local to the failed batch and prevents the outer
     * document-level resilience decorator from replaying already-successful AI work.
     */
    private BatchAnalysisResult analyzeBatchWithRetry(List<PageContent> pages,
                                                       AtomicInteger pageRetryCount,
                                                       AtomicInteger providerCallCount,
                                                       Prompt prompt) {
        int attempt = 0;
        long batchStartedNanos = System.nanoTime();
        while (true) {
            attempt++;
            long attemptStartedNanos = System.nanoTime();
            try {
                BatchAnalysisResult result = analyzeBatch(pages, prompt, providerCallCount);
                if (attempt > 1) {
                    log.info("AI_BATCH_RECOVERED provider={} model={} pages={} attempts={} durationMs={}",
                            PROVIDER, model, pageNumbers(pages), attempt, elapsedMillis(batchStartedNanos));
                }
                return result;
            } catch (TechnicalDependencyException e) {
                boolean retrying = e.retryable() && attempt < pageMaxAttempts;
                boolean splitFallback = !retrying
                        && e.retryable()
                        && e.failureCode() == TechnicalFailureCode.AI_INVALID_RESPONSE
                        && pages.size() > 1;
                log.warn("AI_BATCH_ATTEMPT_FAILED provider={} model={} pages={} attempt={} maxAttempts={} reason={} retrying={} splitFallback={} durationMs={}",
                        PROVIDER, model, pageNumbers(pages), attempt, pageMaxAttempts, e.failureCode(), retrying,
                        splitFallback, elapsedMillis(attemptStartedNanos));
                if (retrying) {
                    pageRetryCount.incrementAndGet();
                    sleepPageBackoff(attempt);
                    continue;
                }
                if (splitFallback) {
                    return analyzeSplitBatchAfterInvalidResponse(
                            pages, pageRetryCount, providerCallCount, prompt, attempt);
                }
                if (e.retryable()) {
                    throw exhaustedBatchFailure(e, attempt);
                }
                throw e.withAttempts(attempt);
            }
        }
    }

    private BatchAnalysisResult analyzeSplitBatchAfterInvalidResponse(List<PageContent> pages,
                                                                       AtomicInteger pageRetryCount,
                                                                       AtomicInteger providerCallCount,
                                                                       Prompt prompt,
                                                                       int failedBatchAttempts) {
        long startedNanos = System.nanoTime();
        int callsBefore = providerCallCount.get();
        log.warn("AI_BATCH_SPLIT_FALLBACK_STARTED provider={} model={} pages={} failedBatchAttempts={} splitPages={}",
                PROVIDER, model, pageNumbers(pages), failedBatchAttempts, pages.size());

        List<DiscoveredSensitiveContent> findings = new ArrayList<>();
        Usage aggregate = new Usage();
        for (PageContent page : pages) {
            try {
                BatchAnalysisResult pageResult = analyzeBatchWithRetry(
                        List.of(page), pageRetryCount, providerCallCount, prompt);
                findings.addAll(pageResult.findings());
                aggregate.add(pageResult.usage());
            } catch (TechnicalDependencyException e) {
                log.warn("AI_BATCH_SPLIT_FALLBACK_FAILED provider={} model={} originalPages={} failedPage={} reason={} attempts={} durationMs={}",
                        PROVIDER, model, pageNumbers(pages), page.pageNumber(), e.failureCode(), e.attempts(),
                        elapsedMillis(startedNanos));
                throw e;
            }
        }

        log.info("AI_BATCH_SPLIT_FALLBACK_RECOVERED provider={} model={} pages={} splitPages={} providerCalls={} durationMs={}",
                PROVIDER, model, pageNumbers(pages), pages.size(), providerCallCount.get() - callsBefore,
                elapsedMillis(startedNanos));
        return new BatchAnalysisResult(findings, aggregate);
    }

    private BatchAnalysisResult analyzeBatch(List<PageContent> pages,
                                              Prompt prompt,
                                              AtomicInteger providerCallCount) {
        return analyzeBatch(pages, prompt, providerCallCount, 0);
    }

    /** W10 (2): {@code securedoc.ai.answer-in-parts.enabled}, default off. */
    private static volatile boolean answerInParts;

    /** W10 (2): switches it (the assistant's wiring at start; tests set and reset it). */
    public static void answerInParts(boolean on) {
        answerInParts = on;
    }

    /** W10 (2): a page's answer cut short is asked again in halves at most this many times over (halves of halves). */
    static final int MAX_PART_DEPTH = 2;
    /** W10 (2): the lines both halves share, so a value on the line where the page is cut is in one whole. */
    static final int PART_OVERLAP_LINES = 3;
    /** W10 (2): a page of fewer lines is not cut in halves. */
    static final int MIN_PART_LINES = 8;

    /**
     * W10 (2, the PoC of 14 Dec 13:23 on the recorded prompts): the model loops on a dense page and its answer runs to the
     * token cap (finish_reason "length"); asked again as it was, at temperature 0, it loops again (a frequency penalty did
     * not help either: 1/4 and 0/2 of the key's items). Asked in two halves sharing {@link #PART_OVERLAP_LINES} lines, the
     * same pages gave 3/4 and 2/2. With the switch on, a one-page KINDS answer cut short is asked again that way, each
     * half under the same page number (an item carries its page and its text, never an offset, so it is placed on the whole
     * page as before), and the two answers are joined, one item for each kind and text. A half cut short again is halved
     * once more; deeper, or a page too short to halve, fails as before.
     */
    private BatchAnalysisResult inParts(PageContent page, Prompt prompt, AtomicInteger providerCallCount, int depth) {
        String[] lines = page.text().split("\n", -1);
        int middle = lines.length / 2;
        String first = String.join("\n", java.util.Arrays.copyOfRange(lines, 0, middle));
        String second = String.join("\n", java.util.Arrays.copyOfRange(lines, Math.max(0, middle - PART_OVERLAP_LINES),
                lines.length));
        log.warn("AI_ANSWER_IN_PARTS provider={} model={} page={} lines={} depth={}", PROVIDER, model,
                page.pageNumber(), lines.length, depth + 1);
        BatchAnalysisResult a = analyzeBatch(List.of(new PageContent(page.pageNumber(), first)), prompt,
                providerCallCount, depth + 1);
        BatchAnalysisResult b = analyzeBatch(List.of(new PageContent(page.pageNumber(), second)), prompt,
                providerCallCount, depth + 1);
        java.util.Map<String, DiscoveredSensitiveContent> joined = new java.util.LinkedHashMap<>();
        for (DiscoveredSensitiveContent f : a.findings()) joined.merge(f.entityType() + "\u0000" + f.matchedText(), f,
                (x, y) -> x.confidence() >= y.confidence() ? x : y);
        for (DiscoveredSensitiveContent f : b.findings()) joined.merge(f.entityType() + "\u0000" + f.matchedText(), f,
                (x, y) -> x.confidence() >= y.confidence() ? x : y);
        Usage usage = new Usage();
        usage.add(a.usage());
        usage.add(b.usage());
        return new BatchAnalysisResult(new ArrayList<>(joined.values()), usage);
    }

    private BatchAnalysisResult analyzeBatch(List<PageContent> pages,
                                              Prompt prompt,
                                              AtomicInteger providerCallCount,
                                              int depth) {
        Map<String, Object> requestBody = new LinkedHashMap<>();
        requestBody.put("model", model);
        requestBody.put("stream", false);
        requestBody.put("temperature", 0);
        if (maxOutputTokens > 0) {
            requestBody.put("max_tokens", maxOutputTokens);
        }
        if (!reasoningEffort.isEmpty()) {
            requestBody.put("reasoning_effort", reasoningEffort);
        }
        requestBody.put("response_format", responseFormat(prompt.schema()));
        requestBody.put("messages", List.of(
                ordered("role", "system", "content", prompt.text()),
                ordered("role", "user", "content", switch (prompt.ask()) {
                    case SECOND_CHECK, SUMMARY -> SensitiveContentPromptBuilder.secondCheckPage(pages.getFirst().text());
                    case KNOWN_NAMES -> SensitiveContentResponseParser.knownNames(pages);
                    case KINDS -> buildBatchUserPrompt(pages);
                })
        ));

        final String body;
        try {
            body = objectMapper.writeValueAsString(requestBody);
        } catch (JacksonException e) {
            throw technical(TechnicalFailureCode.AI_INVALID_RESPONSE, false,
                    "AI request could not be prepared", e);
        }

        HttpRequest.Builder builder = HttpRequest.newBuilder(chatEndpoint)
                .timeout(timeout)
                .header("Content-Type", "application/json");
        if (!apiKey.isBlank()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }
        HttpRequest request = builder.POST(HttpRequest.BodyPublishers.ofString(body)).build();

        final HttpResponse<String> response;
        providerCallCount.incrementAndGet();
        // Task 0152: AI_REQUEST (DEBUG) per request, AI_REQUEST_SLOW (WARN), and the counts for PIPELINE_STATUS.
        long requestStarted = System.nanoTime();
        AiRequestLog.started();
        try {
            response = AiServerRequestLimit.send(chatEndpoint,
                    () -> httpClient.send(request, HttpResponse.BodyHandlers.ofString()));
        } catch (HttpTimeoutException e) {
            AiRequestLog.done(AiRequestLog.Kind.TEXT, AiRequestLog.millisSince(requestStarted), 0, 0, "TIMEOUT", false);
            throw technical(TechnicalFailureCode.AI_TIMEOUT, true, "AI server timed out", e);
        } catch (ConnectException e) {
            AiRequestLog.done(AiRequestLog.Kind.TEXT, AiRequestLog.millisSince(requestStarted), 0, 0, "UNAVAILABLE", false);
            throw technical(TechnicalFailureCode.AI_UNAVAILABLE, true, "AI server is unavailable", e);
        } catch (IOException e) {
            AiRequestLog.done(AiRequestLog.Kind.TEXT, AiRequestLog.millisSince(requestStarted), 0, 0, "IO_FAILED", false);
            throw technical(TechnicalFailureCode.AI_UNAVAILABLE, true, "AI server request failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw technical(TechnicalFailureCode.AI_UNAVAILABLE, false, "AI analysis was interrupted", e);
        } finally {
            AiRequestLog.ended();
        }
        long requestMillis = AiRequestLog.millisSince(requestStarted);
        if (DebugTrace.on()) {
            // Task 0181: the request and the raw answer, with timing, in the development debug trace (values included).
            DebugTrace.record(pages.size() == 1 ? pages.getFirst().pageNumber() : DebugTrace.DOCUMENT, "ai.request",
                    DebugTrace.data("ask", prompt.ask().name(), "promptVersion", prompt.version(), "model", model,
                            "pages", pages.stream().map(PageContent::pageNumber).toList(),
                            "systemPrompt", prompt.text(),
                            "userPrompt", String.valueOf(((Map<?, ?>) ((List<?>) requestBody.get("messages")).get(1)).get("content")),
                            "status", response.statusCode(), "millis", requestMillis, "rawAnswer", response.body()));
        }

        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            AiRequestLog.done(AiRequestLog.Kind.TEXT, requestMillis, 0, 0, "HTTP_" + status, false);
            if (status == 429) {
                throw technical(TechnicalFailureCode.AI_RATE_LIMITED, true, "AI server is rate limited", null);
            }
            if (status == 500 || status == 502 || status == 503 || status == 504) {
                throw technical(TechnicalFailureCode.AI_UNAVAILABLE, true, "AI server is temporarily unavailable", null);
            }
            throw technical(TechnicalFailureCode.AI_REJECTED, false, "AI server rejected the request", null);
        }

        try {
            JsonNode envelope = SensitiveContentResponseParser.readTreeWithoutEcho(
                    objectMapper, response.body(), "Invalid AI answer envelope");
            JsonNode choice = envelope.path("choices").path(0);
            String content = choice.path("message").path("content").asString(null);
            AiRequestLog.done(AiRequestLog.Kind.TEXT, requestMillis,
                    envelope.path("usage").path("prompt_tokens").asLong(0),
                    envelope.path("usage").path("completion_tokens").asLong(0),
                    choice.path("finish_reason").asString("none"), true);
            if ("length".equalsIgnoreCase(choice.path("finish_reason").asString(""))) {
                // Task 0149: one clear line; counts and settings only, never page text.
                log.warn("AI_ANSWER_CUT_SHORT provider={} model={} pages={} hasContent={} maxOutputTokens={} reasoningEffort={}"
                                + " hint=\"the AI server may be thinking before it answers, or the answer cap is too small: set securedoc.ai.reasoning-effort (for example none) or raise securedoc.ai.max-output-tokens\"", PROVIDER, model, pageNumbers(pages),
                        content != null && !content.isBlank(), maxOutputTokens,
                        reasoningEffort.isEmpty() ? "not set" : reasoningEffort);
            }
            if (content == null || content.isBlank()) {
                throw technical(TechnicalFailureCode.AI_INVALID_RESPONSE, true,
                        "AI server returned no analysis content", null);
            }
            if ("length".equalsIgnoreCase(choice.path("finish_reason").asString(""))) {
                if (answerInParts && pages.size() == 1 && prompt.ask() == SensitiveContentAnalysisPort.AnalysisPolicy.Ask.KINDS
                        && depth < MAX_PART_DEPTH && pages.getFirst().text().split("\n", -1).length >= MIN_PART_LINES) {
                    return inParts(pages.getFirst(), prompt, providerCallCount, depth);
                }
                throw technical(TechnicalFailureCode.AI_INVALID_RESPONSE, true,
                        "AI server reached the output limit", null);
            }
            String source = PROVIDER + ":" + model;
            List<DiscoveredSensitiveContent> findings = switch (prompt.ask()) {
                case SECOND_CHECK -> responseParser.parseSecondCheck(content, pages.getFirst(), source);
                case SUMMARY -> responseParser.parseSummary(content, pages.getFirst(), source);
                case KNOWN_NAMES -> responseParser.parseKnownNames(content, pages, source);
                case KINDS -> responseParser.parse(content, pages, PROVIDER, model, source, prompt.version());
            };
            return new BatchAnalysisResult(findings, Usage.from(envelope));
        } catch (TechnicalDependencyException e) {
            throw e;
        } catch (IOException e) {
            throw technical(TechnicalFailureCode.AI_INVALID_RESPONSE, true,
                    "AI answer could not be processed", null);
        }
    }

    /** The answer's shape: a JSON schema where the server is asked for one, plain JSON otherwise. */
    private Map<String, Object> responseFormat(JsonNode schema) {
        if (!structuredOutput || schema == null) return ordered("type", "json_object");
        return ordered("type", "json_schema", "json_schema", ordered("name", "answer", "strict", true, "schema", schema));
    }

    private String buildBatchUserPrompt(List<PageContent> pages) {
        StringBuilder builder = new StringBuilder("Analyze each page independently. Every finding must include its pageNumber.\n");
        for (PageContent page : pages) {
            builder.append("<PAGE number=\"").append(page.pageNumber()).append("\">\n")
                    .append(SensitiveContentPromptBuilder.pageText(page.text()))
                    .append("\n</PAGE>\n");
        }
        return builder.toString();
    }

    /** What the model is told, the shape of its answer, and the version recorded with its findings. */
    private record Prompt(String text, JsonNode schema, String version, AnalysisPolicy.Ask ask) { }

    /** Task 0072: one request for the other kinds, exactly as before, and one for names where they are on. */
    private List<Prompt> prompts(AnalysisPolicy policy) {
        if (policy.ask() != AnalysisPolicy.Ask.KINDS) {
            String version = switch (policy.ask()) {
                case SUMMARY -> SensitiveContentPromptBuilder.SUMMARY_VERSION;
                case KNOWN_NAMES -> SensitiveContentPromptBuilder.KNOWN_NAMES_VERSION;
                default -> SensitiveContentPromptBuilder.SECOND_CHECK_VERSION;
            };
            JsonNode schema = objectMapper.valueToTree(switch (policy.ask()) {
                case SUMMARY -> SUMMARY_SCHEMA;
                case KNOWN_NAMES -> KNOWN_NAMES_SCHEMA;
                default -> SECOND_CHECK_SCHEMA;
            });
            return List.of(new Prompt(SensitiveContentPromptBuilder.text(version), schema, version, policy.ask()));
        }
        List<Prompt> prompts = new ArrayList<>();
        boolean names = SensitiveContentPromptBuilder.asksForNames(policy);
        AnalysisPolicy others = SensitiveContentPromptBuilder.withoutNames(policy);
        if (!names || !others.enabledEntityTypes().isEmpty()) {
            prompts.add(new Prompt(promptBuilder.buildCompact(others), objectMapper.valueToTree(FIND_SCHEMA), VERSION,
                    AnalysisPolicy.Ask.KINDS));
        }
        if (names) {
            prompts.add(new Prompt(promptBuilder.buildNames(), objectMapper.valueToTree(NAMES_SCHEMA),
                    SensitiveContentPromptBuilder.NAMES_VERSION, AnalysisPolicy.Ask.KINDS));
        }
        return prompts;
    }

    private static List<List<PageContent>> inTens(List<PageContent> sentences) {
        List<List<PageContent>> out = new ArrayList<>();
        for (int i = 0; i < sentences.size(); i += 10) {
            out.add(List.copyOf(sentences.subList(i, Math.min(i + 10, sentences.size()))));
        }
        return out;
    }

    // Task 0091: every answer schema has one fixed order, all the way down. The model answers in the schema's order, and
    // Map.of has another order at every start, so the same page got another request after a restart. Built once.
    // Task 0103: every kind found in text (the locked items and the opt-in kinds too).
    static final Map<String, Object> FIND_SCHEMA = findings("SSN", "DATE_OF_BIRTH", "CREDIT_CARD_NUMBER", "CREDIT_SCORE",
            "BANK_ROUTING_NUMBER", "BANK_ACCOUNT_NUMBER", "ITIN", "EIN", "DRIVERS_LICENSE_NUMBER", "PASSPORT_NUMBER", "CVV", "PIN");
    static final Map<String, Object> NAMES_SCHEMA = findings("PERSON_NAME");
    static final Map<String, Object> SECOND_CHECK_SCHEMA = object("found", array(object(
            "kind", oneOf(SensitiveContentResponseParser.SECOND_CHECK_KINDS), "value", text())));
    static final Map<String, Object> SUMMARY_SCHEMA = object("kind", text(), "matter", text(), "people", array(object(
            "name", text(), "role", text(), "alsoCalled", array(text()))));
    static final Map<String, Object> KNOWN_NAMES_SCHEMA = object("answers", array(object(
            "number", ordered("type", "integer"), "is", oneOf(SensitiveContentResponseParser.NAME_USES))));

    private static Map<String, Object> findings(String... kinds) {
        Map<String, Object> page = ordered("type", "integer", "minimum", 1);
        Map<String, Object> confidence = ordered("type", "number", "minimum", 0, "maximum", 1);
        boolean names = kinds.length == 1;
        return object("findings", array(names
                ? object("pageNumber", page, "entityType", oneOf(List.of(kinds)), "matchedText", text(), "confidence", confidence)
                : object("pageNumber", page, "entityType", oneOf(List.of(kinds)), "matchedText", text(), "contextText", text(),
                        "confidence", confidence)));
    }

    private static Map<String, Object> text() {
        return ordered("type", "string");
    }

    private static Map<String, Object> oneOf(List<String> values) {
        return ordered("type", "string", "enum", values);
    }

    private static Map<String, Object> array(Map<String, Object> items) {
        return ordered("type", "array", "items", items);
    }

    /** Every property is required, in this order. */
    private static Map<String, Object> object(Object... namesAndTypes) {
        Map<String, Object> properties = ordered(namesAndTypes);
        return ordered("type", "object", "additionalProperties", false, "properties", properties, "required",
                List.copyOf(properties.keySet()));
    }

    private static Map<String, Object> ordered(Object... keysAndValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) map.put((String) keysAndValues[i], keysAndValues[i + 1]);
        return java.util.Collections.unmodifiableMap(map);
    }

    private String pageNumbers(List<PageContent> pages) {
        return pages.stream().map(page -> Integer.toString(page.pageNumber())).reduce((a, b) -> a + "," + b).orElse("");
    }

    private TechnicalDependencyException exhaustedBatchFailure(TechnicalDependencyException failure, int attempts) {
        return new TechnicalDependencyException(
                failure.dependency(), failure.failureCode(), false, failure.getMessage(), failure).withAttempts(attempts);
    }

    private void sleepPageBackoff(int completedAttempt) {
        long baseMillis = Math.max(0L, pageRetryBackoff.toMillis());
        long sleepMillis = Math.min(5_000L, baseMillis * Math.max(1, completedAttempt));
        if (sleepMillis <= 0L) return;
        try {
            Thread.sleep(sleepMillis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw technical(TechnicalFailureCode.AI_UNAVAILABLE, false, "AI retry was interrupted", e);
        }
    }

    private long elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000L;
    }

    private TechnicalDependencyException technical(TechnicalFailureCode code, boolean retryable,
                                                    String safeMessage, Throwable cause) {
        return new TechnicalDependencyException(TechnicalDependency.AI, code, retryable, safeMessage, cause);
    }

    /** The chat link: a link ending in {@code /chat/completions} as is, one ending in {@code /v1} plus that path. */
    static URI resolveChatEndpoint(String baseUrl) {
        String normalized = baseUrl.trim().replaceAll("/+$", "");
        if (normalized.endsWith("/chat/completions")) {
            return URI.create(normalized);
        }
        if (normalized.endsWith("/v1")) {
            return URI.create(normalized + "/chat/completions");
        }
        return URI.create(normalized + "/v1/chat/completions");
    }

    /** The chat link of an AI link. */
    public static URI chatEndpoint(String baseUrl) {
        return resolveChatEndpoint(baseUrl);
    }

    /** The server's link without the chat path: where {@code /v1/models} is asked. */
    public static String serverRoot(String baseUrl) {
        String normalized = baseUrl.trim().replaceAll("/+$", "");
        if (normalized.endsWith("/chat/completions")) {
            normalized = normalized.substring(0, normalized.length() - "/chat/completions".length());
        }
        if (normalized.endsWith("/v1")) {
            normalized = normalized.substring(0, normalized.length() - "/v1".length());
        }
        return normalized;
    }

    private record BatchAnalysisResult(List<DiscoveredSensitiveContent> findings, Usage usage) { }

    /** Token counts the server reports in {@code usage}; zero when it reports none. */
    private static final class Usage {
        private final AtomicLong promptTokens = new AtomicLong();
        private final AtomicLong completionTokens = new AtomicLong();

        static Usage from(JsonNode envelope) {
            Usage result = new Usage();
            result.promptTokens.set(envelope.path("usage").path("prompt_tokens").asLong(0));
            result.completionTokens.set(envelope.path("usage").path("completion_tokens").asLong(0));
            return result;
        }

        void add(Usage other) {
            if (other == null) return;
            promptTokens.addAndGet(other.promptTokens.get());
            completionTokens.addAndGet(other.completionTokens.get());
        }

        long promptTokens() {
            return promptTokens.get();
        }

        long completionTokens() {
            return completionTokens.get();
        }
    }
}
