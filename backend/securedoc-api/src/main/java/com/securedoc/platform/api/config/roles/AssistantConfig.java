package com.securedoc.platform.api.config.roles;

import com.securedoc.platform.ai.analysis.AiNotConfiguredAnalysisAdapter;
import com.securedoc.platform.ai.analysis.AiServerPoolSensitiveContentAnalysisAdapter;
import com.securedoc.platform.ai.analysis.LocalHeuristicSensitiveContentAnalysisAdapter;
import com.securedoc.platform.ai.analysis.OpenAiCompatibleSensitiveContentAnalysisAdapter;
import com.securedoc.platform.api.config.AiRuntimeProperties;
import com.securedoc.platform.api.config.AiServerPoolConfiguration;
import com.securedoc.platform.api.config.CaseFieldConfig;
import com.securedoc.platform.api.config.roles.CaseMemoryConfig;
import com.securedoc.platform.application.detection.service.SensitiveDataDetectionService;
import com.securedoc.platform.application.port.in.DetectSensitiveDataUseCase;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.ChecksumPort;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.DomainEventPublisher;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.SensitiveDataValidationPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.resilience.ResilientSensitiveContentAnalysisPort;
import com.securedoc.platform.application.resilience.SelectiveRetryExecutor;
import com.securedoc.platform.application.resilience.TenantRoutingSensitiveContentAnalysisPort;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.resilience.TechnicalResilienceProperties;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Task C3 (design chat 11 Dec 19:48): the assistant's wiring, moved from ApplicationServiceConfig unchanged: the kinds
 * list (task 0317), the text AI and its connectors (AI settings, retry, the analysis profiles; tasks 0139, 0149), and the
 * detection service with its switches (the context layer's regions, 0295; the own case values and the case memory's
 * fingerprints, CaseMemoryConfig).
 *
 * <p>Business name (owner 12 Dec 15:44): part of <b>the first check: the clerk and assistants</b>.
 */
@org.springframework.context.annotation.Configuration
public class AssistantConfig {

    /**
     * Task 0317: the kinds list, checked at startup against the finders and proof checks this release holds, with the
     * switch on and off (a broken list refuses startup either way). With the switch on the rules read their kind facts
     * from it; off, they keep their built-in facts.
     */
    @Bean
    public com.securedoc.platform.domain.kinds.KindsList kindsList(
            @org.springframework.beans.factory.annotation.Value(
                    "${" + com.securedoc.platform.domain.kinds.KindsList.SWITCH + ":"
                            + com.securedoc.platform.domain.kinds.KindsList.ON_UNLESS_SET + "}") boolean kindsListEnabled) {
        var list = com.securedoc.platform.application.detection.kinds.KindsListCheck.verify(
                com.securedoc.platform.domain.kinds.KindsList.builtIn());
        // Owner 9 Dec 16:14: with the switch on nothing is locked and a new entity starts from the suggested settings.
        com.securedoc.platform.domain.business.RedactionCatalog.useKindsList(kindsListEnabled);
        org.slf4j.LoggerFactory.getLogger(AssistantConfig.class).info(
                "KINDS_LIST version={} kinds={} presets={} switch={}", list.version(), list.kinds().size(),
                list.presets().size(), kindsListEnabled ? "on" : "off");
        return list;
    }

    @Bean
    @ConfigurationProperties(prefix = "securedoc.ai")
    public AiRuntimeProperties aiRuntimeProperties() {
        return new AiRuntimeProperties();
    }

    @Bean
    public SelectiveRetryExecutor selectiveRetryExecutor(TechnicalResilienceProperties properties) {
        return new SelectiveRetryExecutor(
                Math.max(1, properties.getMaxAttempts()),
                Duration.ofMillis(Math.max(0L, properties.getInitialBackoffMs())));
    }

    /** Task 0149: {@code securedoc.ai.reasoning-effort}, applied to every text connector built below; empty: not sent. */
    private String aiReasoningEffort = "";

    @Bean
    public SensitiveContentAnalysisPort sensitiveContentAnalysisPort(
            AiRuntimeProperties properties,
            SelectiveRetryExecutor selectiveRetryExecutor) {
        aiReasoningEffort = properties.getReasoningEffort();
        SensitiveContentAnalysisPort defaultProfile = buildResilientAnalysisProfile(
                properties.getProvider(), properties.getBaseUrl(), properties.getModel(), properties.getApiKey(),
                properties.getTimeoutSeconds(), properties.getParallelism(), properties.getPageMaxAttempts(),
                properties.getPageRetryBackoffMs(),
                properties.isStructuredOutput(), properties.getMaxOutputTokens(),
                properties.getPageBatchSize(), properties.getPageBatchMaxCharacters(),
                properties.isPoolEnabled(), properties.getPoolNodeUrls(), properties.getPoolMaxConcurrentPerNode(),
                properties.getPoolMaxNodeAttempts(), properties.getPoolHealthProbeTimeoutMs(),
                properties.getPoolHealthCheckIntervalMs(), properties.getPoolCircuitOpenMs(), properties.getPoolQueueWaitMs(),
                properties.isSecondaryEnabled(), properties.getSecondaryProvider(),
                properties.getSecondaryBaseUrl(), properties.getSecondaryModel(), properties.getSecondaryApiKey(),
                properties.getSecondaryTimeoutSeconds(),
                selectiveRetryExecutor, true);

        Map<TenantId, SensitiveContentAnalysisPort> tenantProfiles = new LinkedHashMap<>();
        for (Map.Entry<String, AiRuntimeProperties.TenantProfile> entry : properties.getTenantProfiles().entrySet()) {
            final TenantId tenantId;
            try {
                tenantId = TenantId.fromString(entry.getKey());
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("Invalid tenant UUID in securedoc.ai.tenant-profiles: " + entry.getKey(), e);
            }
            AiRuntimeProperties.TenantProfile profile = entry.getValue();
            if (profile == null) {
                throw new IllegalArgumentException("AI tenant profile must not be null for tenant " + tenantId);
            }

            int timeoutSeconds = positiveOrDefault(profile.getTimeoutSeconds(), properties.getTimeoutSeconds());
            int parallelism = positiveOrDefault(profile.getParallelism(), properties.getParallelism());
            int pageMaxAttempts = positiveOrDefault(profile.getPageMaxAttempts(), properties.getPageMaxAttempts());
            long pageBackoffMs = profile.getPageRetryBackoffMs() >= 0
                    ? profile.getPageRetryBackoffMs()
                    : properties.getPageRetryBackoffMs();
            int secondaryTimeout = positiveOrDefault(profile.getSecondaryTimeoutSeconds(), timeoutSeconds);
            boolean structuredOutput = booleanOrDefault(profile.getStructuredOutput(), properties.isStructuredOutput());
            int maxOutputTokens = nonNegativeOrDefault(profile.getMaxOutputTokens(), properties.getMaxOutputTokens());
            int pageBatchSize = positiveOrDefault(profile.getPageBatchSize(), properties.getPageBatchSize());
            int pageBatchMaxCharacters = positiveOrDefault(profile.getPageBatchMaxCharacters(), properties.getPageBatchMaxCharacters());
            boolean poolEnabled = booleanOrDefault(profile.getPoolEnabled(), properties.isPoolEnabled());
            String poolNodeUrls = stringOrDefault(profile.getPoolNodeUrls(), properties.getPoolNodeUrls());
            int poolMaxConcurrentPerNode = positiveOrDefault(profile.getPoolMaxConcurrentPerNode(), properties.getPoolMaxConcurrentPerNode());
            int poolMaxNodeAttempts = positiveOrDefault(profile.getPoolMaxNodeAttempts(), properties.getPoolMaxNodeAttempts());
            long poolHealthProbeTimeoutMs = nonNegativeOrDefault(profile.getPoolHealthProbeTimeoutMs(), properties.getPoolHealthProbeTimeoutMs());
            long poolHealthCheckIntervalMs = nonNegativeOrDefault(profile.getPoolHealthCheckIntervalMs(), properties.getPoolHealthCheckIntervalMs());
            long poolCircuitOpenMs = nonNegativeOrDefault(profile.getPoolCircuitOpenMs(), properties.getPoolCircuitOpenMs());
            long poolQueueWaitMs = nonNegativeOrDefault(profile.getPoolQueueWaitMs(), properties.getPoolQueueWaitMs());

            SensitiveContentAnalysisPort tenantProfile = buildResilientAnalysisProfile(
                    stringOrDefault(profile.getProvider(), AiRuntimeProperties.CONNECTOR), profile.getBaseUrl(),
                    profile.getModel(), profile.getApiKey(),
                    timeoutSeconds, parallelism, pageMaxAttempts, pageBackoffMs,
                    structuredOutput, maxOutputTokens, pageBatchSize, pageBatchMaxCharacters,
                    poolEnabled, poolNodeUrls, poolMaxConcurrentPerNode, poolMaxNodeAttempts,
                    poolHealthProbeTimeoutMs, poolHealthCheckIntervalMs, poolCircuitOpenMs, poolQueueWaitMs,
                    profile.isSecondaryEnabled(), profile.getSecondaryProvider(), profile.getSecondaryBaseUrl(),
                    profile.getSecondaryModel(), profile.getSecondaryApiKey(), secondaryTimeout,
                    selectiveRetryExecutor, false);
            tenantProfiles.put(tenantId, tenantProfile);
        }

        return new TenantRoutingSensitiveContentAnalysisPort(
                defaultProfile, tenantProfiles, properties.isRequireTenantProfile());
    }

    private SensitiveContentAnalysisPort buildResilientAnalysisProfile(
            String provider,
            String baseUrl,
            String model,
            String apiKey,
            int timeoutSeconds,
            int parallelism,
            int pageMaxAttempts,
            long pageRetryBackoffMs,
            boolean structuredOutput,
            int maxOutputTokens,
            int pageBatchSize,
            int pageBatchMaxCharacters,
            boolean poolEnabled,
            String poolNodeUrls,
            int poolMaxConcurrentPerNode,
            int poolMaxNodeAttempts,
            long poolHealthProbeTimeoutMs,
            long poolHealthCheckIntervalMs,
            long poolCircuitOpenMs,
            long poolQueueWaitMs,
            boolean secondaryEnabled,
            String secondaryProvider,
            String secondaryBaseUrl,
            String secondaryModel,
            String secondaryApiKey,
            int secondaryTimeoutSeconds,
            SelectiveRetryExecutor selectiveRetryExecutor,
            boolean allowHeuristic) {
        SensitiveContentAnalysisPort primary = buildPrimaryAnalysisProvider(
                provider, baseUrl, model, apiKey, timeoutSeconds, parallelism,
                pageMaxAttempts, pageRetryBackoffMs, structuredOutput, maxOutputTokens,
                pageBatchSize, pageBatchMaxCharacters,
                poolEnabled, poolNodeUrls, poolMaxConcurrentPerNode, poolMaxNodeAttempts,
                poolHealthProbeTimeoutMs, poolHealthCheckIntervalMs, poolCircuitOpenMs, poolQueueWaitMs,
                allowHeuristic);
        SensitiveContentAnalysisPort secondary = null;
        if (secondaryEnabled) {
            secondary = buildAnalysisProvider(
                    secondaryProvider, secondaryBaseUrl, secondaryModel, secondaryApiKey,
                    secondaryTimeoutSeconds, parallelism, pageMaxAttempts, pageRetryBackoffMs,
                    structuredOutput, maxOutputTokens, pageBatchSize, pageBatchMaxCharacters, false);
        }
        return new ResilientSensitiveContentAnalysisPort(primary, secondary, selectiveRetryExecutor);
    }

    private SensitiveContentAnalysisPort buildPrimaryAnalysisProvider(
            String providerValue,
            String baseUrl,
            String model,
            String apiKey,
            int timeoutSeconds,
            int parallelism,
            int pageMaxAttempts,
            long pageRetryBackoffMs,
            boolean structuredOutput,
            int maxOutputTokens,
            int pageBatchSize,
            int pageBatchMaxCharacters,
            boolean poolEnabled,
            String poolNodeUrls,
            int poolMaxConcurrentPerNode,
            int poolMaxNodeAttempts,
            long poolHealthProbeTimeoutMs,
            long poolHealthCheckIntervalMs,
            long poolCircuitOpenMs,
            long poolQueueWaitMs,
            boolean allowHeuristic) {
        String provider = providerValue == null ? "" : providerValue.trim().toLowerCase();
        if (!poolEnabled || AiRuntimeProperties.HEURISTIC.equals(provider)) {
            return buildAnalysisProvider(providerValue, baseUrl, model, apiKey, timeoutSeconds, parallelism,
                    pageMaxAttempts, pageRetryBackoffMs, structuredOutput, maxOutputTokens,
                    pageBatchSize, pageBatchMaxCharacters, allowHeuristic);
        }
        if (model == null || model.isBlank() || poolNodeUrls == null || poolNodeUrls.isBlank()) {
            return new AiNotConfiguredAnalysisAdapter();
        }

        Duration timeout = Duration.ofSeconds(Math.max(1, timeoutSeconds));
        int boundedParallelism = Math.max(1, Math.min(16, parallelism));
        int boundedPageAttempts = Math.max(1, Math.min(5, pageMaxAttempts));
        Duration pageBackoff = Duration.ofMillis(Math.max(0L, pageRetryBackoffMs));
        int boundedMaxConcurrent = Math.max(1, Math.min(64, poolMaxConcurrentPerNode));
        List<AiServerPoolSensitiveContentAnalysisAdapter.NodeDefinition> nodes =
                AiServerPoolConfiguration.parse(poolNodeUrls).stream()
                        .map(node -> new AiServerPoolSensitiveContentAnalysisAdapter.NodeDefinition(
                                node.id(), node.baseUrl(), boundedMaxConcurrent))
                        .toList();

        return new AiServerPoolSensitiveContentAnalysisAdapter(
                nodes, model, timeout, boundedParallelism, boundedPageAttempts, pageBackoff,
                apiKey, structuredOutput, Math.max(0, maxOutputTokens),
                Math.max(1, Math.min(8, pageBatchSize)),
                Math.max(1_000, Math.min(200_000, pageBatchMaxCharacters)),
                Duration.ofMillis(Math.max(100L, poolHealthProbeTimeoutMs)),
                Duration.ofMillis(Math.max(0L, poolHealthCheckIntervalMs)),
                Duration.ofMillis(Math.max(0L, poolCircuitOpenMs)),
                Duration.ofMillis(Math.max(0L, poolQueueWaitMs)),
                Math.max(1, Math.min(nodes.size(), poolMaxNodeAttempts))).withReasoningEffort(aiReasoningEffort);
    }

    /**
     * Task 0139: the one connector (the OpenAI-compatible chat format), or the rules alone ({@code heuristic}, tests and
     * tools). No link or no model: the AI is not configured and the pages that need it go to a person.
     */
    private SensitiveContentAnalysisPort buildAnalysisProvider(String providerValue,
                                                               String baseUrl,
                                                               String model,
                                                               String apiKey,
                                                               int timeoutSeconds,
                                                               int parallelism,
                                                               int pageMaxAttempts,
                                                               long pageRetryBackoffMs,
                                                               boolean structuredOutput,
                                                               int maxOutputTokens,
                                                               int pageBatchSize,
                                                               int pageBatchMaxCharacters,
                                                               boolean allowHeuristic) {
        String provider = providerValue == null || providerValue.isBlank()
                ? AiRuntimeProperties.CONNECTOR : providerValue.trim().toLowerCase();
        Duration timeout = Duration.ofSeconds(Math.max(1, timeoutSeconds));
        int boundedParallelism = Math.max(1, Math.min(16, parallelism));
        int boundedPageAttempts = Math.max(1, Math.min(5, pageMaxAttempts));
        Duration pageBackoff = Duration.ofMillis(Math.max(0L, pageRetryBackoffMs));

        return switch (provider) {
            case AiRuntimeProperties.CONNECTOR -> baseUrl == null || baseUrl.isBlank() || model == null || model.isBlank()
                    ? new AiNotConfiguredAnalysisAdapter()
                    : new OpenAiCompatibleSensitiveContentAnalysisAdapter(
                            baseUrl, model, apiKey, timeout, boundedParallelism, boundedPageAttempts, pageBackoff,
                            structuredOutput, Math.max(0, maxOutputTokens),
                            Math.max(1, Math.min(8, pageBatchSize)),
                            Math.max(1_000, Math.min(200_000, pageBatchMaxCharacters)))
                            .withReasoningEffort(aiReasoningEffort);
            case AiRuntimeProperties.HEURISTIC -> {
                if (!allowHeuristic) {
                    throw new IllegalArgumentException("Heuristic adapter cannot be configured for a tenant or AI failover");
                }
                yield new LocalHeuristicSensitiveContentAnalysisAdapter();
            }
            default -> throw new IllegalArgumentException("Unsupported securedoc.ai provider: " + providerValue
                    + " (use " + AiRuntimeProperties.CONNECTOR + ")");
        };
    }

    private int positiveOrDefault(int value, int fallback) {
        return value > 0 ? value : fallback;
    }

    private int nonNegativeOrDefault(int value, int fallback) {
        return value >= 0 ? value : fallback;
    }

    private long nonNegativeOrDefault(long value, long fallback) {
        return value >= 0L ? value : fallback;
    }

    private String stringOrDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private boolean booleanOrDefault(Boolean value, boolean fallback) {
        return value == null ? fallback : value;
    }

    // --- Detection service ---

    /**
     * Task 0295 (Source A): the context layer's table-cell source from {@code securedoc.detection.context-layer.regions}:
     * {@code reader-lines} (default) none, the pages' lines only; {@code docling} the reading service's
     * {@code /v1/regions} at {@code securedoc.detection.context-layer.regions-url} (by default
     * {@code securedoc.reading.python.url}). Any other value, or docling without an address,
     * stops the start (refused, never guessed).
     */
    public static com.securedoc.platform.application.port.out.PageRegionsPort pageRegions(String setting, String url) {
        String value = setting == null ? "" : setting.strip().toLowerCase(java.util.Locale.ROOT);
        if (value.isEmpty() || value.equals("reader-lines")) return null;
        if (!value.equals("docling")) {
            throw new IllegalStateException("securedoc.detection.context-layer.regions must be reader-lines or docling");
        }
        if (url == null || url.isBlank()) {
            throw new IllegalStateException("securedoc.detection.context-layer.regions=docling needs "
                    + "securedoc.detection.context-layer.regions-url or securedoc.reading.python.url "
                    + "(a reading service started with --regions docling)");
        }
        return new com.securedoc.platform.infrastructure.regions.ReadingServicePageRegions(url, Duration.ofSeconds(5),
                Duration.ofSeconds(60));
    }

    @Bean
    public DetectSensitiveDataUseCase detectSensitiveDataUseCase(
            DocumentRepository documentRepository,
            PackageRepository packageRepository,
            ArtifactRepository artifactRepository,
            StoragePort storagePort,
            SensitiveContentAnalysisPort semanticAnalysisPort,
            SensitiveDataDetectionPort detectionPort,
            SensitiveDataValidationPort validationPort,
            TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
            TextExtractionPort textExtractionPort,
            FindingRepository findingRepository,
            DomainEventPublisher eventPublisher,
            AuditService auditService,
            ChecksumPort checksumPort,
            com.securedoc.platform.application.port.out.PageRouteRepository pageRouteRepository,
            com.securedoc.platform.application.port.out.PageImagePort pageImagePort,
            com.securedoc.platform.application.port.out.VisionModelPort visionModelPort,
            com.securedoc.platform.application.casefields.CaseFieldService caseFields,
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.ai.empty-answer.long-page-characters:8000}") int emptyAnswerLongPage,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.OTHER_LABEL_BEATS_SHAPE_VALUE) boolean otherLabelBeatsShape,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.DATE_ROLE_VALUE) boolean dateRole,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.ID_PAGES_TO_PERSON_VALUE) boolean idPagesToPerson,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.MERGE_KEEPS_COVER_VALUE) boolean mergeKeepsCover,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.COLUMN_HEADER_WORDS_VALUE) boolean columnHeaderWords,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.SCORE_BY_ITS_BUREAU_VALUE) boolean scoreByItsBureau,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.SCORE_COLUMN_ROWS_VALUE) boolean scoreColumnRows,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.LETTER_PAIR_MISREADS_VALUE) boolean letterPairMisreads,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.BOX_ON_LETTERS_TO_PERSON_VALUE) boolean boxOnLettersToPerson,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.CONTEXT_ROW_PLACEMENT_VALUE) boolean contextRowPlacement,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.LABEL_INSIDE_CAPTION_VALUE) boolean labelInsideCaption,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.SLASHED_LABEL_AFTER_VALUE_VALUE) boolean slashedLabelAfterValue,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.SLANTED_TEXT_TO_PERSON_VALUE) boolean slantedTextToPerson,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.DOUBTFUL_READING_TO_PERSON_VALUE) boolean doubtfulReadingToPerson,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.INK_WITHOUT_WORDS_TO_PERSON_VALUE) boolean inkWithoutWordsToPerson,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.TURNED_DIGITS_TO_PERSON_VALUE) boolean turnedDigitsToPerson,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.WASHINGTON_LICENCE_VALUE) boolean washingtonLicence,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.TWO_DIGIT_BIRTH_YEAR_VALUE) boolean twoDigitBirthYear,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.HELD_COVER_WHOLE_VALUE_VALUE) boolean heldCoverWholeValue,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.HELD_BOX_ONTO_ROW_VALUE_VALUE) boolean heldBoxOntoRowValue,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.LOOK_ALIKE_DIGITS_TO_PERSON_VALUE) boolean lookAlikeDigitsToPerson,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.VALUE_ACROSS_MARKS_VALUE) boolean valueAcrossMarks,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.ID_DATE_FORMS_VALUE) boolean idDateForms,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.GLUED_LABEL_VALUE_VALUE) boolean gluedLabelValue,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.TITLE_NUMBER_VALUE) boolean titleNumber,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.LICENCE_WORD_ON_LICENCE_VALUE) boolean licenceWordOnLicence,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.FIELD_NUMBER_VOUCHES_VALUE) boolean fieldNumberVouches,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.LAST_FOUR_FORMS_VALUE) boolean lastFourForms,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.MASKED_CARD_OWN_TEXT_VALUE) boolean maskedCardOwnText,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.CARD_DIGITS_AGREE_VALUE) boolean cardDigitsAgree,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.CARD_CONTEXT_PROPOSALS_VALUE) boolean cardContextProposals,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.MONTH_NAME_DASH_DATE_VALUE) boolean monthNameDashDate,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.SCORE_MODEL_NUMBER_VALUE) boolean scoreModelNumber,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.CAPTION_VALUE_NOT_READ_VALUE) boolean captionValueNotRead,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.ID_TWO_READERS_VALUE) boolean idTwoReaders,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_OTHER_DATE_VALUE) boolean finalCheckOtherDate,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.SSN_NAMED_KIND_QUOTE_VALUE) boolean ssnNamedKindQuote,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.VISION_CARD_BOX_TRIM_VALUE) boolean visionCardBoxTrim,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.FINAL_COVER_SPENDS_VALUE) boolean finalCoverSpends,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.ABOVE_CAPTION_ONLY_VALUE) boolean aboveCaptionOnly,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.DATE_STRAY_MARK_VALUE) boolean dateStrayMark,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.CHECKSUM_RUN_VALUE) boolean checksumRun,
            org.springframework.beans.factory.ObjectProvider<CaseFieldConfig.Parts> caseFieldParts,
            @org.springframework.beans.factory.annotation.Value(
                    "${" + com.securedoc.platform.domain.kinds.KindsList.SWITCH + ":"
                            + com.securedoc.platform.domain.kinds.KindsList.ON_UNLESS_SET + "}") boolean kindsListEnabled,
            org.springframework.beans.factory.ObjectProvider<com.securedoc.platform.application.port.out.ListKindSettings>
                    listKindSettings,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.EVIDENCE_RECORD_VALUE) boolean evidenceRecord,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.SAME_VALUE_VALUE) boolean sameValueCopies,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.NEAR_CARD_COPY_VALUE) boolean nearCardCopies,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.PARTIAL_DATE_OF_BIRTH_VALUE) boolean partialDateOfBirth,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.UNREADABLE_DATE_OF_BIRTH_VALUE) boolean unreadableDateOfBirth,
            // Task 0394: a cover's glyph margin stops at a word of another row (default off).
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.COVER_MARGIN_TRIM_VALUE) boolean coverMarginTrim,
            // Task 0295 (R3): the context layer's confirm step (default off; named on STARTUP_SETTINGS).
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.CONTEXT_LAYER_VALUE) boolean contextLayer,
            // Task 0295 (Source A; owner 9 Dec 08:50): where the layer's table cells come from (default reader-lines).
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.CONTEXT_REGIONS_VALUE) String contextRegions,
            // Its address: a service started with --regions docling (by default the reading service's own address).
            @org.springframework.beans.factory.annotation.Value(
                    "${securedoc.detection.context-layer.regions-url:${securedoc.reading.python.url:}}") String regionsUrl) {
        // Task 0049: the checksum port is the page batch results'. Task 0064: routed pages are read by vision.
        return new SensitiveDataDetectionService(
                documentRepository, packageRepository, artifactRepository,
                storagePort, semanticAnalysisPort, detectionPort, validationPort, tenantRedactionPolicyRepository, textExtractionPort, findingRepository,
                eventPublisher, auditService, checksumPort,
                new SensitiveDataDetectionService.Vision(pageRouteRepository,
                        new com.securedoc.platform.application.vision.VisionPageReader(artifactRepository, storagePort,
                                pageImagePort, visionModelPort)))
                // Task 0295 (R3): a held value whose context names its kind and whose own check passes is covered.
                .withContextLayer(contextLayer)
                .withPageRegions(contextLayer ? pageRegions(contextRegions, regionsUrl) : null)
                // Task 0140 (LV-009): "nothing found" on a long page or one with words written to a model: a person.
                .withEmptyAnswerCheck(new com.securedoc.platform.application.detection.service.EmptyAnswerCheck(
                        Math.max(0, emptyAnswerLongPage)))
                // Task 0298: every other copy of a found value (same letters and digits) is covered with it.
                .withSameValueCopies(sameValueCopies)
                // Task 0380: a run of digits one digit from a proven card on its page is covered with it (default off).
                .withNearCardCopies(nearCardCopies)
                // Task 0378: a partial date under its own date-of-birth label is covered (default off).
                .withPartialDateOfBirth(partialDateOfBirth)
                // Task 0377: an unreadable date of birth under its clear label, boxed at its words or ink, is covered.
                .withUnreadableDateOfBirth(unreadableDateOfBirth)
                .withCoverMarginTrim(coverMarginTrim)
                // Task 0130 (owner decision 6): the case's own field values; a Sensitive one is never opened here.
                .withOwnCaseValues((tenantId, packageId) -> packageRepository.findByIdAndTenantId(packageId, tenantId)
                        .flatMap(com.securedoc.platform.domain.document.DocumentPackage::businessRecordId)
                        .map(record -> caseFields.get(record, tenantId).values().stream()
                                .filter(value -> !value.sensitive())
                                .map(com.securedoc.platform.application.casefields.CaseFieldSnapshot.Value::value)
                                .filter(java.util.Objects::nonNull)
                                .toList())
                        .orElse(java.util.List.of()))
                // Task 0313: a business's own number is no SSN (a); a date's role decides its kind (b). Both default off.
                .withOtherLabelBeatsShape(otherLabelBeatsShape)
                // Task 0313 (a): with keys, SSN and ITIN findings carry a keyed fingerprint for the case gate.
                .withValueFingerprints(otherLabelBeatsShape ? CaseMemoryConfig.valueFingerprints(caseFieldParts.getIfAvailable()) : null)
                // Task 0318 fix: with the evidence record on and keys set, every text finding's value fingerprint, for
                // the case gate's 'rep' slot (recorded only).
                .withRepeatFingerprints(evidenceRecord ? CaseMemoryConfig.valueFingerprints(caseFieldParts.getIfAvailable()) : null)
                .withDateRole(dateRole)
                // Owner 14 Dec 08:51: every identity document's page to a person (default on).
                .withIdPagesToPerson(idPagesToPerson)
                // A rule's cover is kept where only the AI would hold the same place (default on).
                .withMergeKeepsCover(mergeKeepsCover)
                // A header word of a kind over a column labels the values under it (default on).
                .withColumnHeaderWords(columnHeaderWords)
                .withScoreByItsBureau(scoreByItsBureau)
                // A misread row name still names its row; a score with no label in a covered column goes to a person (default off).
                .withScoreColumnRows(scoreColumnRows)
                .withLetterPairMisreads(letterPairMisreads)
                // A vision box on letters only, its value's digits nowhere on the page, also sends the page to a person (default off).
                .withBoxOnLettersToPerson(boxOnLettersToPerson)
                // An AI value OCR misread is placed, for a person, on the row its context's neighbour line points to (default off).
                .withContextRowPlacement(contextRowPlacement)
                // The caption over a value labels it when its own label stands one letter off among other words, as in a caption of several languages (default on).
                .withLabelInsideCaption(labelInsideCaption)
                // A label after the value that a slash joins to the label of another thing ("(Account / Contract)") is no proof alone: both labels stand and a person decides (default on).
                .withSlashedLabelAfterValue(slashedLabelAfterValue)
                // A page with text set at a slant goes to a person (default on).
                .withSlantedTextToPerson(slantedTextToPerson)
                .withDoubtfulReadingToPerson(doubtfulReadingToPerson)
                // A scanned page with ink and no words read goes to a person (default off).
                .withInkWithoutWordsToPerson(inkWithoutWordsToPerson)
                // A sideways line with a long number no finder recognised goes to a person, boxed whole (default off).
                .withTurnedDigitsToPerson(turnedDigitsToPerson)
                .withWashingtonLicence(washingtonLicence)
                .withTwoDigitBirthYear(twoDigitBirthYear)
                .withHeldCoverWholeValue(heldCoverWholeValue)
                // A held vision box on its label's letters only also takes in the row's value of its kind (default off).
                .withHeldBoxOntoRowValue(heldBoxOntoRowValue)
                // A vision value whose box words differ from it only by look-alike digits goes to a person (default off).
                .withLookAlikeDigitsToPerson(lookAlikeDigitsToPerson)
                .withValueAcrossMarks(valueAcrossMarks)
                .withIdDateForms(idDateForms)
                .withGluedLabelValue(gluedLabelValue)
                .withTitleNumber(titleNumber)
                .withLicenceWordOnLicence(licenceWordOnLicence)
                .withFieldNumberVouches(fieldNumberVouches)
                .withLastFourForms(lastFourForms)
                .withDateStrayMark(dateStrayMark)
                .withMaskedCardOwnText(maskedCardOwnText)
                .withCardDigitsAgree(cardDigitsAgree)
                .withCardContextProposals(cardContextProposals)
                .withMonthNameDashDate(monthNameDashDate)
                .withScoreModelNumber(scoreModelNumber)
                .withCaptionValueNotRead(captionValueNotRead)
                .withIdTwoReaders(idTwoReaders)
                .withFinalCheckOtherDate(finalCheckOtherDate)
                .withSsnNamedKindQuote(ssnNamedKindQuote)
                .withVisionCardBoxTrim(visionCardBoxTrim)
                .withAboveCaptionOnly(aboveCaptionOnly)
                .withFinalCoverSpends(finalCoverSpends) // check 1, work10c cause 2 (design chat 15 Dec 06:03; default off)
                // Task 0344: card and routing numbers proven by their checksum in vision's reading (default off).
                .withChecksumRun(checksumRun)
                // Task 0317: with the kinds-list switch on, the data-only kinds an entity has on are looked for.
                .withListKindsWhen(kindsListEnabled, com.securedoc.platform.domain.kinds.KindsList.builtIn(),
                        listKindSettings.getIfAvailable())
                // Task 0318: every finding of the text path carries its evidence record (recorded only). Default off.
                .withEvidenceRecord(evidenceRecord);
    }
}
