package com.securedoc.platform.api.debug;

import com.securedoc.platform.ai.analysis.OpenAiCompatibleSensitiveContentAnalysisAdapter;
import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.ai.analysis.VisionModelAdapter;
import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand;
import com.securedoc.platform.application.detection.service.SensitiveDataDetectionService;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.PageRouteRepository;
import com.securedoc.platform.application.port.out.PdfRedactionPort;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.VisionModelPort;
import com.securedoc.platform.application.secondcheck.FinalPatternCheck;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.vision.VisionPageReader;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.business.PageBatchSettings;
import com.securedoc.platform.domain.business.RedactionCatalog;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.business.VisionSettings;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.document.Page;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.ArtifactId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.FindingId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.PageRoute;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;
import com.securedoc.platform.infrastructure.extraction.HybridPdfTextExtractionAdapter;
import com.securedoc.platform.infrastructure.extraction.PdfBoxTextExtractionAdapter;
import com.securedoc.platform.infrastructure.extraction.PdfPageImageAdapter;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceProperties;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrAdapter;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import com.securedoc.platform.infrastructure.redaction.PdfBoxBurnFlatRedactionAdapter;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Task 0181: the page-replay tool (test scope only, never in the jar; run it with
 * {@code test-tools\page-replay\Replay-Page.ps1}). One document, or some of its pages, goes through the product's own
 * steps: the reader (PDF text, routing, straightening, OCR), the rule readers, the AI and vision proposals, the own-label
 * rule and the detection service's decisions, the redaction of what is covered, and the final check of the finished file.
 * Everything is written as the debug trace's bundle ({@code <out>/<case>/<file>/page-<n>/}). Stores are in memory; no
 * database and no running app.
 *
 * <p>Settings (environment): {@code REPLAY_FILE} the PDF; {@code REPLAY_PAGES} pages ("3", "1,4-6"; empty: all);
 * or {@code REPLAY_LIST}, a list file of many PDFs replayed in one run, each with its pages and answers ({@link #entries});
 * {@code REPLAY_OUT} the trace folder; {@code REPLAY_CASE} the case folder's name; {@code REPLAY_AI} {@code off} (rules
 * only), {@code live} (the models in {@code REPLAY_AI_SETTINGS}, lexavault-ai.properties) or {@code recorded} (the AI's
 * proposals and the vision model's items from the earlier bundle {@code REPLAY_ANSWERS}, the file's folder; no model is
 * asked); {@code REPLAY_KINDS} the kinds on (default: the catalog's defaults and the benchmark's extra kinds);
 * {@code REPLAY_MASK_LAST_FOUR} {@code true} (default) or {@code false}; task 0201: {@code REPLAY_KEEPING} {@code on}
 * (default: the final check also runs as before the finished file is kept) or {@code off}, {@code REPLAY_MARKED}
 * {@code true} (default: the test-licence mark, as in a benchmark) or {@code false}; task 0224: {@code REPLAY_READING}
 * {@code standard} (default) or {@code python} (detection's pages read by the reading service at
 * {@code REPLAY_READING_URL}); task 0228: {@code REPLAY_0228} {@code on} (default: the check before keeping gets the
 * covered values read with detection's reading and, under python, places vision items on the python reading of the
 * finished page too, as the app does now) or {@code off} (as a python round ran before 0228); task 0266:
 * {@code REPLAY_CLEAN_UP} {@code on} (under python: the service cleans each page before reading it) or {@code off}
 * (default); {@code REPLAY_READING_TURNED} {@code on} (default, as the app; under python: text printed sideways is read again turned) or
 * {@code off}; {@code REPLAY_CONTEXT_LAYER} {@code on} (the context layer's confirm step, in detection and
 * the rules) or {@code off} (default), with {@code REPLAY_CONTEXT_REGIONS} {@code docling} (table cells from
 * {@code REPLAY_CONTEXT_REGIONS_URL}, default {@code http://127.0.0.1:8786}) or {@code reader-lines} (default);
 * task 0300: {@code REPLAY_TURNED_TEXT} {@code on} (default, as the app; turned text read as words, in detection's reading and in
 * the verification of the redacted copy) or {@code off}; task 0390: {@code REPLAY_MRZ_CHECK} {@code on} (default, as the
 * app) or {@code off}, {@code REPLAY_ZONE_ROW_GUARD} {@code on} or {@code off} (default); task 0398: {@code REPLAY_MRZ_ZONE_REPAIR} {@code on} or
 * {@code off} (default); task 0395: {@code REPLAY_SAME_PAGE_COPIES} {@code on} or
 * {@code off} (default); owner 14 Dec 08:51: {@code REPLAY_ID_PAGES} {@code on} (default, as the app: every identity
 * document's page gets a page check for a person) or {@code off}. Test-set documents only.</p>
 */
class PageReplayTool {

    private static final ObjectMapper JSON = JsonMapper.builderWithJackson2Defaults().build();

    /** Task 0300: REPLAY_TURNED_TEXT, for the reading and for the verification of the redacted copy. */
    private boolean turnedText;
    /** The app's switch: before keeping, the final check reads every page again (on by default, as the app). */
    private boolean finalCheckEveryPage = true;
    /** Task 0390: REPLAY_MRZ_CHECK, for the rules and the redaction's zone lines. */
    private boolean mrzCheck;
    private static final Set<EntityType> BENCHMARK_KINDS = EnumSet.of(EntityType.BANK_ROUTING_NUMBER,
            EntityType.BANK_ACCOUNT_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER,
            EntityType.EIN, EntityType.ITIN, EntityType.CREDIT_SCORE);

    private final TenantId tenantId = TenantId.of(UUID.randomUUID());
    private final List<Finding> saved = new CopyOnWriteArrayList<>();
    private final Map<Integer, PageRoute> routes = new LinkedHashMap<>();
    private byte[] pdf;
    private DocumentPackage pkg;
    private Document document;
    private Artifact original;
    /** Task 0201: the finished file the redaction service stored at BEFORE_KEEPING, when the check held nothing. */
    private byte[] keptFile;
    private TenantRedactionPolicy policy;

    /** One file to replay: its pages ("" for all) and, for a recorded replay, the earlier bundle's file folder. */
    record Entry(Path pdf, String pages, Path answers) {
    }

    @Test
    void replay() throws Exception {
        String list = env("REPLAY_LIST", "");
        String file = env("REPLAY_FILE", "");
        assumeTrue(!list.isBlank() || !file.isBlank(),
                "REPLAY_FILE or REPLAY_LIST not set: the page-replay tool runs only from its scripts");
        if (list.isBlank()) {
            String answers = env("REPLAY_ANSWERS", "");
            String ai = env("REPLAY_AI", "");
            if (!answers.isBlank() && !ai.isBlank() && !ai.equalsIgnoreCase("recorded")) {
                throw new IllegalArgumentException("REPLAY_ANSWERS is set but REPLAY_AI is " + ai + ": answers mean recorded");
            }
            replayFile(new Entry(Path.of(file).toAbsolutePath(), env("REPLAY_PAGES", ""),
                    answers.isBlank() ? null : Path.of(answers).toAbsolutePath()));
            return;
        }
        // Many files in one run, each with its own state; a file that fails is reported and the run goes on, but the
        // run itself then fails, so a gate never reads a partial run as a whole one. The check of the redacted copy
        // stopping the file is the product failing safe, not the replay failing: it is reported as stopped and counts.
        List<Entry> entries = entries(Path.of(list));
        List<String> failed = new ArrayList<>();
        int stopped = 0;
        for (Entry entry : entries) {
            try {
                new PageReplayTool().replayFile(entry);
            } catch (TechnicalDependencyException e) {
                if (stoppedByVerification(e)) {
                    stopped++;
                    System.out.println("REPLAY_STOPPED " + entry.pdf() + " " + e.failureCode());
                } else {
                    failed.add(entry.pdf().getFileName().toString());
                    System.out.println("REPLAY_FAILED " + entry.pdf() + " " + e.getClass().getSimpleName());
                }
            } catch (Exception | AssertionError e) {
                failed.add(entry.pdf().getFileName().toString());
                System.out.println("REPLAY_FAILED " + entry.pdf() + " " + e.getClass().getSimpleName());
            }
        }
        System.out.println("REPLAY_LIST_DONE files=" + entries.size() + " stopped=" + stopped + " failed=" + failed.size());
        assertTrue(failed.isEmpty(), "files that failed: " + failed);
    }

    /** The redacted copy failed its safety check (a cover not covering, or a covered value still in its text). */
    static boolean stoppedByVerification(TechnicalDependencyException e) {
        return e.dependency() == TechnicalDependency.REDACTION && SAFETY_STOPS.contains(e.failureCode());
    }

    /**
     * The redacted copy's safety stops: Verify's checks on the copy, and a cover Find asked for that the copy lacks.
     * Matched by code, not message: Verify's message names the value it found.
     */
    private static final java.util.Set<TechnicalFailureCode> SAFETY_STOPS = java.util.EnumSet.of(
            TechnicalFailureCode.REDACTION_TARGETS_NOT_APPLIED,
            TechnicalFailureCode.REDACTION_OUTPUT_EMPTY,
            TechnicalFailureCode.REDACTION_TEXT_LAYER_REMAINS,
            TechnicalFailureCode.REDACTION_ANNOTATIONS_REMAIN,
            TechnicalFailureCode.REDACTION_HIDDEN_CONTENT_REMAINS,
            TechnicalFailureCode.REDACTION_REGION_NOT_COVERED,
            TechnicalFailureCode.REDACTION_OUTPUT_UNPARSABLE,
            TechnicalFailureCode.REDACTION_VALUE_IN_OUTPUT_TEXT,
            TechnicalFailureCode.REDACTION_VALUE_LEFT_ON_CHECKED_PAGE);

    /**
     * The list file: one file per line, tab-separated: the PDF, its pages ("" or "-" for all) and the earlier bundle's
     * file folder whose answers are used again ("-" for none). Blank lines and lines starting with # are skipped.
     */
    static List<Entry> entries(Path list) throws Exception {
        List<Entry> entries = new ArrayList<>();
        for (String line : Files.readAllLines(list)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] parts = line.split("\t", -1);
            if (parts.length != 3) throw new IllegalArgumentException("a list line is pdf<TAB>pages<TAB>answers: " + line);
            String pages = parts[1].trim().equals("-") ? "" : parts[1].trim();
            Path answers = parts[2].trim().equals("-") ? null : Path.of(parts[2].trim()).toAbsolutePath();
            entries.add(new Entry(Path.of(parts[0].trim()).toAbsolutePath(), pages, answers));
        }
        if (entries.isEmpty()) throw new IllegalArgumentException("the list names no file: " + list);
        return entries;
    }

    private void replayFile(Entry entry) throws Exception {
        Path source = entry.pdf();
        pdf = Files.readAllBytes(source);
        int pageCount;
        try (var doc = org.apache.pdfbox.Loader.loadPDF(pdf)) {
            pageCount = doc.getNumberOfPages();
        }
        Set<Integer> pages = pages(entry.pages(), pageCount);
        String ai = entry.answers() != null ? "recorded" : env("REPLAY_AI", "off").toLowerCase(java.util.Locale.ROOT);
        if (ai.equals("recorded") && (entry.answers() == null || !Files.isDirectory(entry.answers()))) {
            throw new IllegalArgumentException("not a folder of an earlier bundle: " + entry.answers());
        }
        Path out = Path.of(env("REPLAY_OUT", ".run/debug/replay")).toAbsolutePath();
        String caseRef = env("REPLAY_CASE", "replay");
        Properties settings = ai.equals("live") ? aiSettings() : new Properties();
        // Recorded: vision only when the earlier run had it (its answers are used again); live: when a model is named.
        boolean vision = ai.equals("recorded")
                ? !steps(entry.answers(), "vision.decided").isEmpty()
                : ai.equals("live") && !settings.getProperty("securedoc.ai.vision.model", "").isBlank();

        policy = policy(vision);
        fixture(source.getFileName().toString(), pageCount);
        // Pages not asked for are read by nothing: their route is set, so vision does not read them either.
        for (int p = 1; p <= pageCount; p++) {
            if (!pages.contains(p)) routes.put(p, new PageRoute(p, PageRoute.Path.FAST, Set.of(), null, List.of()));
        }

        TesseractOcrProperties ocrSettings = new TesseractOcrProperties();
        // REPLAY_PAGE_TURN (default on, as the app) reads a page scanned sideways or upside down turned upright.
        ocrSettings.setPageTurn(env("REPLAY_PAGE_TURN", "on").equalsIgnoreCase("on"));
        // REPLAY_SAVED_READINGS (a folder): a page image read before is read from its saved result when nothing that
        // could change the reading changed (SavedReadingsOcr); REPLAY_SAVED_READINGS_KEY is the reader's fingerprint.
        String savedReadings = env("REPLAY_SAVED_READINGS", "");
        TesseractOcrAdapter tesseract = savedReadings.isBlank() ? new TesseractOcrAdapter(ocrSettings)
                : new SavedReadingsOcr(ocrSettings, Path.of(savedReadings), env("REPLAY_SAVED_READINGS_KEY", ""));
        // Task 0224: REPLAY_READING=python reads detection's pages through the reading service (REPLAY_READING_URL,
        // default http://127.0.0.1:8765), as a python run does; the final check and the burn check stay standard.
        boolean python = env("REPLAY_READING", "standard").equalsIgnoreCase("python");
        if (python) {
            if (!savedReadings.isBlank()) {
                throw new IllegalArgumentException("saved readings are for the built-in reader only: the reading service's pages read fresh");
            }
            ReadingServiceProperties reading = new ReadingServiceProperties();
            reading.setUrl(env("REPLAY_READING_URL", "http://127.0.0.1:8765"));
            // Task 0266: REPLAY_CLEAN_UP=on asks the service to clean each page first (the app's internal switch).
            reading.setCleanUp(env("REPLAY_CLEAN_UP", "off").equalsIgnoreCase("on"));
            reading.setTurnedText(env("REPLAY_READING_TURNED", "on").equalsIgnoreCase("on"));
            tesseract = new TesseractOcrAdapter(ocrSettings, reading);
        }
        // Task 0300: REPLAY_TURNED_TEXT=on reads turned text as words, as the app's switch does.
        turnedText = env("REPLAY_TURNED_TEXT", "on").equalsIgnoreCase("on");
        HybridPdfTextExtractionAdapter reader = new HybridPdfTextExtractionAdapter(
                new PdfBoxTextExtractionAdapter().withTurnedText(turnedText), tesseract, ocrSettings);
        TextExtractionPort onlyThesePages = new OnlyPages(reader, pages);
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        // Tasks 0390 and 0398: the machine-readable zone check as the app sets it (REPLAY_MRZ_CHECK on|off, default on, as the
        // app), and the zone repair (REPLAY_MRZ_ZONE_REPAIR on|off, default off, as the app).
        mrzCheck = env("REPLAY_MRZ_CHECK", "on").equalsIgnoreCase("on");
        rules.mrzCheck(mrzCheck);
        rules.mrzOcrTolerant(mrzCheck);
        com.securedoc.platform.application.detection.ownlabel.MrzZone.repair(
                env("REPLAY_MRZ_ZONE_REPAIR", "off").equalsIgnoreCase("on"));
        // Task 0295: the context layer as the app's switches set it.
        boolean contextLayer = env("REPLAY_CONTEXT_LAYER", "off").equalsIgnoreCase("on");
        boolean doclingCells = env("REPLAY_CONTEXT_REGIONS", "reader-lines").equalsIgnoreCase("docling");
        rules.contextLayer(contextLayer);
        Path answers = ai.equals("recorded") ? entry.answers() : null;
        SensitiveContentAnalysisPort semantic = switch (ai) {
            // As the app runs locally (application-local.yml): a thinking model's thinking off, a 2048-token answer cap,
            // two pages per call; each can be set in the settings file (B, QUEUE-C 11:16: without them qwen3.5 spent
            // the whole answer on thinking and every page was AI_ANSWER_NOT_USABLE).
            case "live" -> new OpenAiCompatibleSensitiveContentAnalysisAdapter(
                    settings.getProperty("securedoc.ai.base-url"), settings.getProperty("securedoc.ai.model"),
                    settings.getProperty("securedoc.ai.api-key", ""), Duration.ofMinutes(5), 2, 2,
                    Duration.ofMillis(500), true, number(settings, "securedoc.ai.max-output-tokens", 2048),
                    number(settings, "securedoc.ai.page-batch-size", 2),
                    number(settings, "securedoc.ai.page-batch-max-characters", 14_000))
                    .withReasoningEffort(reasoningEffort(settings));
            case "recorded" -> recordedProposals(answers);
            default -> request -> new SensitiveContentAnalysisPort.AnalysisOutput(List.of());
        };
        RecordedCheckVision finalCheckVision = null;
        if (vision && ai.equals("recorded")) {
            if (steps(answers, "finalCheck.vision.decided").isEmpty()) {
                System.out.println("REPLAY_NOTE the earlier bundle has no finalCheck.vision.decided (written before this"
                        + " step was recorded): the final check runs without vision");
            } else {
                finalCheckVision = new RecordedCheckVision(recordedCheckAnswers(answers));
            }
        }
        VisionModelPort visionModel = !vision ? null : ai.equals("recorded") ? recordedVision(answers, "vision.decided")
                : new VisionModelAdapter(settings.getProperty("securedoc.ai.vision.base-url",
                        settings.getProperty("securedoc.ai.base-url")), settings.getProperty("securedoc.ai.vision.model"),
                        settings.getProperty("securedoc.ai.api-key", ""), Duration.ofMinutes(5), true)
                        .withReasoningEffort(reasoningEffort(settings))
                        .withMaxOutputTokens(number(settings, "securedoc.ai.vision.max-output-tokens", 4096));
        PdfPageImageAdapter images = new PdfPageImageAdapter(tesseract);
        SensitiveDataDetectionService detection = new SensitiveDataDetectionService(new Documents(), new Packages(),
                new Artifacts(), new Storage(), semantic, rules, rules, new Policies(), onlyThesePages, new Findings(),
                event -> { }, new AuditService(record -> { }), null,
                visionModel == null ? null : new SensitiveDataDetectionService.Vision(new Routes(),
                        new VisionPageReader(new Artifacts(), new Storage(), images, visionModel)));
        // Owner 14 Dec 08:51: every identity document's page to a person (REPLAY_ID_PAGES on|off, default on, as the app).
        // The search's switches as the app sets them (each at its DetectionSettings default; REPLAY_SWITCHES overrides).
        Map<String, Boolean> switches = ReplaySwitches.apply(new ReplaySwitches.Targets(rules, detection),
                env("REPLAY_SWITCHES", ""));
        detection.withIdPagesToPerson(!env("REPLAY_ID_PAGES", "on").equalsIgnoreCase("off"));
        detection.withContextLayer(contextLayer).withPageRegions(contextLayer && doclingCells
                ? new com.securedoc.platform.infrastructure.regions.ReadingServicePageRegions(
                        env("REPLAY_CONTEXT_REGIONS_URL", "http://127.0.0.1:8786"), Duration.ofSeconds(5),
                        Duration.ofSeconds(60))
                : null);

        DebugTrace.install(new DebugTraceWriter(out), true);
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target(caseRef, source.getFileName().toString()),
                true)) {
            DebugTrace.record(DebugTrace.DOCUMENT, "replay", DebugTrace.data("file", source.toString(),
                    "pages", List.copyOf(pages), "ai", ai, "answers", answers == null ? null : answers.toString(),
                    "kinds", policy.enabledEntityTypes().stream().map(Enum::name).sorted().toList(),
                    "maskSsnLastFour", policy.maskSsnLastFour(), "vision", vision, "reading", python ? "PYTHON" : "STANDARD",
                    "contextLayer", contextLayer, "contextRegions", contextLayer && doclingCells ? "DOCLING" : "READER_LINES",
                    "switches", switches));
            var command = DetectSensitiveDataCommand.of(document.id(), pkg.id(), tenantId, CorrelationId.generate());
            ReadingScope.using(python ? ReadingEngine.PYTHON : ReadingEngine.STANDARD, () -> {
                detection.execute(command);
                return null;
            });
            missed(env("REPLAY_MISS", ""));

            // The finished file: what is covered is burned in, as the redaction step does; the rest waits for a person.
            List<RedactionTarget> targets = new ArrayList<>();
            List<Finding> waiting = new ArrayList<>();
            for (Finding f : saved) {
                if (f.status() == FindingStatus.CONFIRMED && f.location().hasBoundingBox()) {
                    BoundingBox b = f.location().boundingBox();
                    targets.add(new RedactionTarget(f.location().pageNumber(), b.left(), b.top(), b.width(), b.height()));
                } else if (f.status() != FindingStatus.DISMISSED) {
                    waiting.add(f);
                }
            }
            PdfRedactionPort redaction = new PdfBoxBurnFlatRedactionAdapter(tesseract);
            byte[] finished;
            var output = redaction.redact(new ByteArrayInputStream(pdf), targets,
                    policy.searchableRedactedPages() ? PdfRedactionPort.RedactionOptions.SEARCHABLE
                            : PdfRedactionPort.RedactionOptions.IMAGE_ONLY);
            try (var content = output.redactedPdfContent(); InputStream in = content.openStream()) {
                finished = in.readAllBytes();
            }
            Path finishedFile = out.resolve(DebugTraceWriter.segment(caseRef))
                    .resolve(DebugTraceWriter.segment(source.getFileName().toString())).resolve("finished.pdf");
            Files.createDirectories(finishedFile.getParent());
            Files.write(finishedFile, finished);
            DebugTrace.record(DebugTrace.DOCUMENT, "redaction", DebugTrace.data("covered", targets.size(),
                    "forAPerson", waiting.size(), "finishedFile", finishedFile.toString()));

            // Before keeping, the app's check reads every page again, the pages a person looked at too (on by default);
            // REPLAY_FINAL_CHECK_EVERY_PAGE=off as the app with the switch off.
            finalCheckEveryPage = !env("REPLAY_FINAL_CHECK_EVERY_PAGE", "on").equalsIgnoreCase("off");
            // REPLAY_MRZ_HOLD_BOX (on|off, the app's default when unset): a readable zone birth date is held at its row.
            boolean mrzHoldBox = env("REPLAY_MRZ_HOLD_BOX", Boolean.parseBoolean(
                    com.securedoc.platform.application.settings.DetectionSettings.MRZ_HOLD_BOX_DEFAULT) ? "on" : "off")
                    .equalsIgnoreCase("on");
            // REPLAY_FINAL_CHECK_LABELS_UNDER_COVERS (on|off, the app's default when unset): label words under a cover still
            // name the value below them. On, the check before review is given the original's pages, as the app gives
            // them (keeping goes through the app's service, which always does); off, as before.
            boolean labelsUnderCovers = env("REPLAY_FINAL_CHECK_LABELS_UNDER_COVERS", Boolean.parseBoolean(
                    com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_LABELS_UNDER_COVERS_DEFAULT)
                    ? "on" : "off").equalsIgnoreCase("on");
            FinalPatternCheck check = new FinalPatternCheck(onlyThesePages, rules).withEveryPage(finalCheckEveryPage)
                    .withMrzHoldBox(mrzHoldBox).withLabelsUnderCovers(labelsUnderCovers);
            // The final check reads the finished page with its own prompt, as the app does (second-check vision), and in
            // recorded mode gets its own recorded answer back (finalCheck.vision.decided), never detection's (A, 11:34).
            VisionModelPort checkVision = !vision ? null : ai.equals("recorded") ? finalCheckVision
                    : new VisionModelAdapter(settings.getProperty("securedoc.ai.vision.base-url",
                            settings.getProperty("securedoc.ai.base-url")), settings.getProperty("securedoc.ai.vision.model"),
                            settings.getProperty("securedoc.ai.api-key", ""), Duration.ofMinutes(5), true,
                            VisionModelAdapter.SECOND_CHECK_VERSION)
                            .withReasoningEffort(reasoningEffort(settings))
                            .withMaxOutputTokens(number(settings, "securedoc.ai.vision.max-output-tokens", 4096));
            if (checkVision != null) check = check.withVision(new Routes(), images, checkVision);
            // Task 0228: as the app is wired (ApplicationServiceConfig); REPLAY_0228=off: as a python round ran before.
            boolean with0228 = !env("REPLAY_0228", "on").equalsIgnoreCase("off");
            ReadingEngine platformReading = python ? ReadingEngine.PYTHON : ReadingEngine.STANDARD;
            if (with0228) check = check.withPlatformReading(platformReading);
            if (finalCheckVision != null) finalCheckVision.moment(FinalPatternCheck.Moment.BEFORE_REVIEW);
            FinalPatternCheck.Result result = labelsUnderCovers
                    ? check.run(tenantId, document.id(), policy, () -> new ByteArrayInputStream(finished), targets,
                            List.of(), List.of(), pagesAPersonWillSee(waiting), waiting,
                            FinalPatternCheck.Moment.BEFORE_REVIEW, null, null,
                            asked -> originalPages(onlyThesePages, pdf, asked))
                    : check.run(tenantId, document.id(), policy, () -> new ByteArrayInputStream(
                    finished), targets, List.of(), List.of(), pagesAPersonWillSee(waiting), waiting,
                    FinalPatternCheck.Moment.BEFORE_REVIEW,
                    null);
            DebugTrace.record(DebugTrace.DOCUMENT, "finalCheck.result", DebugTrace.data(
                    "pagesChecked", result.pagesChecked(), "pagesToCheck", result.pagesToCheck().size(),
                    "audit", result.auditDetail()));
            if (!env("REPLAY_KEEPING", "on").equalsIgnoreCase("off")) {
                keeping(check, onlyThesePages, tesseract, finishedFile.getParent(),
                        with0228 ? platformReading : ReadingEngine.STANDARD, finalCheckVision);
            }
        } finally {
            DebugTrace.uninstall();
        }
        Path bundle = out.resolve(DebugTraceWriter.segment(caseRef))
                .resolve(DebugTraceWriter.segment(source.getFileName().toString()));
        System.out.println("REPLAY_BUNDLE " + bundle);
        if (answers != null) {
            // A recorded run's final-check hold the replay does not make means the replay cannot judge that place: the
            // run held the value for a person, the replay lets it through, so a pass or fail there is the replay's.
            List<Hold> recordedHolds = holds(answers);
            List<Hold> missing = missingHolds(recordedHolds, holds(bundle));
            System.out.println("REPLAY_HOLDS recorded=" + recordedHolds.size() + " missing=" + missing.size());
            for (Hold h : missing) {
                System.out.println("REPLAY_HOLD_MISSING page=" + h.page() + " kind=" + h.kind() + " box="
                        + (h.box() == null ? null : java.util.Arrays.toString(h.box())));
            }
        }
        for (Finding f : saved) {
            System.out.println("REPLAY_FINDING page=" + f.location().pageNumber() + " kind=" + f.entityType()
                    + " status=" + f.status() + " reason=" + (f.placement() == null ? null : f.placement().reason()));
        }
    }

    /**
     * Task 0216 (leak traps): {@code REPLAY_MISS} "page:left,top,width,height" (0-1 of the page) takes away every
     * finding on that page whose box overlaps the place by at least 30 % of the smaller box, as if detection had not found
     * it: the value is left uncovered in the finished file, and the final check must hold it. Empty: nothing taken away.
     */
    private void missed(String place) {
        if (place.isBlank()) return;
        String[] pageAndBox = place.split(":");
        int page = Integer.parseInt(pageAndBox[0].trim());
        double[] b = java.util.Arrays.stream(pageAndBox[1].split(",")).mapToDouble(s -> Double.parseDouble(s.trim())).toArray();
        List<Finding> gone = saved.stream().filter(f -> f.location().pageNumber() == page && f.location().hasBoundingBox())
                .filter(f -> {
                    BoundingBox x = f.location().boundingBox();
                    double w = Math.max(0, Math.min(b[0] + b[2], x.left() + x.width()) - Math.max(b[0], x.left()));
                    double h = Math.max(0, Math.min(b[1] + b[3], x.top() + x.height()) - Math.max(b[1], x.top()));
                    return w * h >= 0.3 * Math.min(b[2] * b[3], x.width() * x.height());
                }).toList();
        saved.removeAll(gone);
        System.out.println("REPLAY_MISSED " + gone.size() + " kinds=" + gone.stream().map(f -> f.entityType().name()).toList());
    }

    /**
     * Task 0201: the final check as the app runs it before the finished file is kept
     * ({@code DocumentRedactionService.finalCheckAsksForAPerson}, {@code BEFORE_KEEPING}; in a benchmark nearly every
     * final check runs there). Every finding still waiting is taken as proposed (one with a place confirmed; a page
     * check or one without a place marked as looked at), and the product's own redaction service makes the finished
     * file and runs the check: its targets with the kept last four, the test-licence mark ({@code REPLAY_MARKED},
     * default {@code true}, as in a benchmark) and the values read again from the original. Without the audit trail no
     * page counts as finished by a person, so every page is read again (the safe side). In recorded mode the check gets
     * the earlier bundle's final-check answers back, as at BEFORE_REVIEW. {@code REPLAY_KEEPING=off} skips it.
     */
    /** The original's pages asked for, read as Find read them. */
    private static Map<Integer, TextExtractionPort.PageText> originalPages(TextExtractionPort reading, byte[] pdf,
                                                                          Set<Integer> asked) {
        Map<Integer, TextExtractionPort.PageText> out = new HashMap<>();
        for (TextExtractionPort.PageText page : reading.extractReadable(new ByteArrayInputStream(pdf), "application/pdf",
                asked).pages()) {
            out.put(page.pageNumber(), page);
        }
        return out;
    }

    private void keeping(FinalPatternCheck check, TextExtractionPort reading, TesseractOcrAdapter tesseract, Path bundle,
                         ReadingEngine findReading, RecordedCheckVision recordedVision) throws Exception {
        ActorId person = ActorId.of(UUID.randomUUID());
        int waiting = (int) saved.stream().filter(f -> f.status() == FindingStatus.DETECTED).count();
        int asProposed = acceptAsProposed(saved, person);
        int lookedAt = waiting - asProposed;
        if (document.status() == DocumentStatus.DETECTING) document.startRedaction();
        boolean marked = !env("REPLAY_MARKED", "true").equalsIgnoreCase("false");
        DebugTrace.record(DebugTrace.DOCUMENT, "keeping", DebugTrace.data("asProposed", asProposed,
                "lookedAt", lookedAt, "marked", marked, "coveredValuesReading", findReading.name()));
        // As the stand-in reviewer of a run: when the check holds values, it accepts each held value that has a place as
        // proposed and the file is made and checked again, until it is kept, a held value has no place (a person must
        // place it), or the rounds a run gives a case are spent.
        boolean isKept = false;
        List<Finding> held = List.of();
        int round = 0;
        while (round < STAND_IN_ROUNDS) {
            round++;
            if (recordedVision != null) recordedVision.moment(FinalPatternCheck.Moment.BEFORE_KEEPING);
            isKept = keepOnce(check, reading, tesseract, findReading, marked);
            held = saved.stream().filter(f -> f.status() == FindingStatus.DETECTED).toList();
            DebugTrace.record(DebugTrace.DOCUMENT, "finalCheck.keeping.round", DebugTrace.data("round", round,
                    "kept", isKept, "held", held.size()));
            if (isKept || held.isEmpty() || !standInActs(held, person)) break;
        }
        if (keptFile != null) Files.write(bundle.resolve("kept.pdf"), keptFile);
        DebugTrace.record(DebugTrace.DOCUMENT, "finalCheck.keeping.result", DebugTrace.data(
                "kept", isKept, "held", held.size(), "rounds", round,
                "kinds", held.stream().map(f -> f.entityType().name()).toList()));
        System.out.println("REPLAY_KEEPING kept=" + isKept + " held=" + held.size() + " rounds=" + round);
    }

    /**
     * The app's switches for the check before keeping that are on by default, by property name, each set by the replay
     * as the app sets it; beside each, the replay setting that sets it ({@code PageReplayToolKeepingTest} fails when the
     * app's redaction reads another one that is on by default).
     */
    static final Set<String> KEEPING_SWITCHES_SET = Set.of(
            // REPLAY_FINAL_CHECK_EVERY_PAGE (on unless off): the check and the redaction service.
            "securedoc.redaction.final-check-every-page.enabled",
            // The check reads with vision whenever the replay has a vision answer (REPLAY_AI recorded or live).
            "securedoc.test.final-check-vision.enabled",
            // REPLAY_MRZ_CHECK (on unless off): the rules and the redaction service's zone lines, both settings.
            "securedoc.detection.mrz-check.enabled",
            "securedoc.detection.mrz-check.ocr-tolerant.enabled",
            // REPLAY_MRZ_HOLD_BOX (the app's default unless set): the check's hold of a zone birth date at its row.
            "securedoc.redaction.mrz-hold-box.enabled",
            // REPLAY_FINAL_CHECK_LABELS_UNDER_COVERS (the app's default unless set): label words under a cover still name the value.
            "securedoc.redaction.final-check-labels-under-covers.enabled");

    /** As many keeping rounds as a run's stand-in reviewer gives one case. */
    static final int STAND_IN_ROUNDS = 6;

    /**
     * The stand-in reviewer's turn on what the check held: a value with a place is accepted as proposed, a page check is
     * marked looked at. Returns false, and acts on nothing, when a held value has no place: a person must place it,
     * so the case stops there, as in a run.
     */
    static boolean standInActs(List<Finding> held, ActorId person) {
        boolean unplaced = held.stream().anyMatch(f -> !f.location().hasBoundingBox()
                && f.entityType() != EntityType.UNREAD_PAGE);
        if (unplaced) return false;
        acceptAsProposed(held, person);
        return true;
    }

    /** One keeping: the finished file is made and checked; true when it is kept. */
    private boolean keepOnce(FinalPatternCheck check, TextExtractionPort reading, TesseractOcrAdapter tesseract,
                             ReadingEngine findReading, boolean marked) throws Exception {
        com.securedoc.platform.application.redaction.result.RedactDocumentResult kept =
                new com.securedoc.platform.application.redaction.service.DocumentRedactionService(new Documents(),
                        new Packages(), new Artifacts(), new Findings(), new Storage(),
                        new PdfBoxBurnFlatRedactionAdapter(tesseract),
                        new com.securedoc.platform.infrastructure.redaction.PdfBoxRedactionVerificationAdapter()
                                .withTurnedText(turnedText),
                        new com.securedoc.platform.infrastructure.checksum.Sha256ChecksumAdapter(), event -> { },
                        new AuditService(record -> { }), new Policies(), reading)
                        .withNonProductionMark(() -> marked)
                        .withTestMark(new com.securedoc.platform.infrastructure.redaction.PdfBoxTestMark())
                        .withFinalCheck(check).withFindReading(findReading)
                        .withFinalCheckEveryPage(finalCheckEveryPage)
                        // Task 0390: the zone's known lines (as the app) and the zone-row guard (REPLAY_ZONE_ROW_GUARD).
                        .withMrzZone(mrzCheck, mrzCheck)
                        .withZoneRowGuard(env("REPLAY_ZONE_ROW_GUARD", "off").equalsIgnoreCase("on"))
                        // Task 0395 (group A): exact copies of covered values on their page (REPLAY_SAME_PAGE_COPIES).
                        .withSamePageCopies(env("REPLAY_SAME_PAGE_COPIES", "off").equalsIgnoreCase("on"))
                        // T37: turned card covers (REPLAY_TURNED_CARD_COVERS on|off, default off, as the app).
                        .withTurnedCardCovers(env("REPLAY_TURNED_CARD_COVERS", "off").equalsIgnoreCase("on"))
                        .execute(com.securedoc.platform.application.redaction.command.RedactDocumentCommand.of(
                                document.id(), pkg.id(), tenantId, CorrelationId.generate()));
        return kept.redactedArtifactId() != null;
    }

    /**
     * The pages the app's check before review counts as seen by a person: those with a finding still waiting (a person
     * will see them in review), so it does not read them again.
     */
    static Set<Integer> pagesAPersonWillSee(List<Finding> waiting) {
        Set<Integer> pages = new java.util.TreeSet<>();
        waiting.forEach(f -> pages.add(f.location().pageNumber()));
        return pages;
    }

    /**
     * A person who accepts what was proposed: each waiting finding with a box is confirmed (redacted as proposed);
     * one without a box, or a page check, is looked at and dismissed, so nothing waits when keeping starts. Returns
     * how many were confirmed.
     */
    static int acceptAsProposed(List<Finding> findings, ActorId person) {
        int asProposed = 0;
        for (Finding f : List.copyOf(findings)) {
            if (f.status() != FindingStatus.DETECTED) continue;
            if (f.location().hasBoundingBox() && f.entityType() != EntityType.UNREAD_PAGE) {
                f.confirm(person, "replay: as proposed");
                asProposed++;
            } else {
                f.dismiss(person, "replay: looked at");
            }
        }
        return asProposed;
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    /** "3", "1,4-6"; empty: every page. A page the document does not have is refused. */
    static Set<Integer> pages(String spec, int pageCount) {
        Set<Integer> pages = new TreeSet<>();
        if (spec.isBlank()) {
            for (int p = 1; p <= pageCount; p++) pages.add(p);
            return pages;
        }
        for (String part : spec.split(",")) {
            String[] range = part.trim().split("-");
            int from = Integer.parseInt(range[0].trim());
            int to = range.length > 1 ? Integer.parseInt(range[1].trim()) : from;
            for (int p = from; p <= to; p++) {
                if (p < 1 || p > pageCount) throw new IllegalArgumentException("page " + p + " is not in the document");
                pages.add(p);
            }
        }
        return pages;
    }

    /** The local profile's {@code reasoning-effort} ({@code none}) unless the settings file names another. */
    static String reasoningEffort(Properties settings) {
        return settings.getProperty("securedoc.ai.reasoning-effort", "none").strip();
    }

    static int number(Properties settings, String key, int localDefault) {
        String value = settings.getProperty(key, "").strip();
        return value.isEmpty() ? localDefault : Integer.parseInt(value);
    }

    private static Properties aiSettings() throws Exception {
        Path file = Path.of(env("REPLAY_AI_SETTINGS", "../../lexavault-ai.properties"));
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            p.load(in);
        }
        if (p.getProperty("securedoc.ai.base-url", "").isBlank() || p.getProperty("securedoc.ai.model", "").isBlank()) {
            throw new IllegalStateException("REPLAY_AI=live needs securedoc.ai.base-url and securedoc.ai.model in " + file);
        }
        return p;
    }

    private TenantRedactionPolicy policy(boolean vision) {
        Set<EntityType> kinds = EnumSet.noneOf(EntityType.class);
        String named = env("REPLAY_KINDS", "");
        if (named.isBlank()) {
            kinds.addAll(RedactionCatalog.onByDefault());
            kinds.addAll(BENCHMARK_KINDS);
        } else {
            for (String k : named.split(",")) kinds.add(EntityType.valueOf(k.trim()));
        }
        kinds.retainAll(RedactionCatalog.kinds());
        boolean lastFour = !"false".equalsIgnoreCase(env("REPLAY_MASK_LAST_FOUR", "true"));
        return new TenantRedactionPolicy(tenantId, kinds, 0.80, ReviewMode.UNCERTAIN_ONLY, lastFour, Instant.now(), true,
                PageBatchSettings.DEFAULTS, Set.of(), Set.of(), true,
                new VisionSettings(vision, VisionSettings.DEFAULTS.ocrThreshold()), false, false, true);
    }

    /** The AI's proposals as an earlier bundle recorded them ({@code ai.proposals}), per page asked. */
    private static SensitiveContentAnalysisPort recordedProposals(Path answers) throws Exception {
        List<SensitiveContentAnalysisPort.DiscoveredSensitiveContent> all = new ArrayList<>();
        for (JsonNode step : steps(answers, "ai.proposals")) {
            int page = step.path("page").asInt();
            for (JsonNode p : step.path("data").path("proposals")) {
                all.add(new SensitiveContentAnalysisPort.DiscoveredSensitiveContent(p.path("kind").asString(), page,
                        p.path("value").asString(), p.path("context").asString(null), p.path("confidence").asDouble(),
                        p.path("detector").asString("recorded"), p.path("version").asString("recorded")));
            }
        }
        return request -> {
            Set<Integer> asked = new java.util.HashSet<>();
            request.pages().forEach(p -> asked.add(p.pageNumber()));
            return new SensitiveContentAnalysisPort.AnalysisOutput(
                    all.stream().filter(d -> asked.contains(d.pageNumber())).toList());
        };
    }

    /**
     * The vision model's items as an earlier bundle recorded them (detection's {@code vision.decided}, or the final check's
     * {@code finalCheck.vision.decided}), on the page as given. A page
     * the model did not read then is not read now.
     */
    private static VisionModelPort recordedVision(Path answers, String stepName) throws Exception {
        Map<Integer, VisionPageResult> byPage = new HashMap<>();
        for (JsonNode step : steps(answers, stepName)) {
            int page = step.path("page").asInt();
            byPage.put(page, visionResult(page, step.path("data")));
        }
        return new VisionModelPort() {
            @Override
            public VisionPageResult read(com.securedoc.platform.application.port.out.PageImagePort.PageImage image,
                                         int page, java.util.Set<VisionPageResult.Kind> asked) {
                VisionPageResult recorded = byPage.get(page);
                return recorded == null ? VisionPageResult.notRead(page, null, "NOT_RECORDED") : recorded.onlyOf(asked);
            }
        };
    }

    /** One recorded vision answer, as the step {@code vision.decided} or {@code finalCheck.vision.decided} holds it. */
    static VisionPageResult visionResult(int page, JsonNode data) {
        if (!data.path("read").asBoolean()) {
            return VisionPageResult.notRead(page, data.path("code").asString(null), data.path("reason").asString("NOT_READ"));
        }
        AiModel model = new AiModel("recorded", "recorded", AiModel.NO_DIGEST);
        List<VisionPageResult.Item> items = new ArrayList<>();
        for (JsonNode item : data.path("items")) {
            JsonNode b = item.path("box");
            // The model's own characters and label words come back too: placing an item on the page's words needs them.
            items.add(new VisionPageResult.Item(VisionPageResult.Kind.valueOf(item.path("kind").asString()),
                    b.isArray() ? new BoundingBox(b.get(0).asDouble(), b.get(1).asDouble(), b.get(2).asDouble(),
                            b.get(3).asDouble()) : null, item.path("checkLine").asBoolean(),
                    item.path("text").asString(null), item.path("labelWords").asString(null)));
        }
        return VisionPageResult.READ_IN_PART.equals(data.path("reason").asString(null))
                ? VisionPageResult.readInPart(page, model, items)
                : VisionPageResult.read(page, model, items, data.path("incomplete").asBoolean());
    }

    /**
     * One look of the final check's vision model at a page in a recorded run, with the check it belonged to: its moment,
     * whether a person had finished the page, and the check's place among the page's checks (one check can look more
     * than once).
     */
    record RecordedCheckAnswer(String moment, boolean checkedByAPerson, int check, VisionPageResult result) {
    }

    /**
     * The final check's recorded vision answers per page, in the order the run asked. A run can look at a page more than
     * once (before a person accepted what was proposed and after), and the answers differ; giving every check the last
     * one replays a page the run never saw at that moment. Each answer belongs to the check whose result follows it; one
     * with no result after it (a bundle written before results were recorded) has no moment.
     */
    static Map<Integer, List<RecordedCheckAnswer>> recordedCheckAnswers(Path answers) throws Exception {
        Map<Integer, List<RecordedCheckAnswer>> byPage = new HashMap<>();
        for (Path trace : traces(answers)) {
            JsonNode root = JSON.readTree(trace.toFile());
            int page = root.path("page").asInt();
            List<VisionPageResult> waiting = new ArrayList<>();
            int check = 0;
            for (JsonNode step : root.path("steps")) {
                String name = step.path("step").asString();
                if ("finalCheck.vision.decided".equals(name)) {
                    waiting.add(visionResult(page, step.path("data")));
                } else if ("finalCheck.result".equals(name) && !waiting.isEmpty()) {
                    JsonNode data = step.path("data");
                    check++;
                    for (VisionPageResult r : waiting) {
                        byPage.computeIfAbsent(page, p -> new ArrayList<>()).add(new RecordedCheckAnswer(
                                data.path("moment").asString(null), data.path("checkedByAPerson").asBoolean(), check, r));
                    }
                    waiting.clear();
                }
            }
            check++;
            for (VisionPageResult r : waiting) {
                byPage.computeIfAbsent(page, p -> new ArrayList<>()).add(new RecordedCheckAnswer(null, false, check, r));
            }
        }
        return byPage;
    }

    /** The recorded answer for the first look of the first check the replay runs at {@code moment}. */
    static VisionPageResult pick(List<RecordedCheckAnswer> answers, FinalPatternCheck.Moment moment) {
        return pick(answers, moment, 1, 1);
    }

    /**
     * The recorded answer for the replay's {@code round}-th check at {@code moment}, its {@code look}-th look at the
     * page: the run's checks of that moment are taken in their order, so the replay's second check before keeping gets
     * what the run's second check before keeping saw (the page as the stand-in's accepted covers left it). Past the
     * run's last check or look, the last one. With no check of that moment in the run, the run's first look at the
     * page (the finished page as redaction left it).
     */
    static VisionPageResult pick(List<RecordedCheckAnswer> answers, FinalPatternCheck.Moment moment, int round, int look) {
        if (answers == null || answers.isEmpty()) return null;
        String at = moment == null ? null : moment.name();
        List<List<RecordedCheckAnswer>> checks = new ArrayList<>(answers.stream()
                .filter(a -> java.util.Objects.equals(a.moment(), at))
                .collect(java.util.stream.Collectors.groupingBy(RecordedCheckAnswer::check, java.util.TreeMap::new,
                        java.util.stream.Collectors.toList())).values());
        if (checks.isEmpty()) return answers.get(0).result();
        List<RecordedCheckAnswer> check = checks.get(Math.min(round, checks.size()) - 1);
        return check.get(Math.min(look, check.size()) - 1).result();
    }

    /**
     * The final check's recorded vision answers, given out by the check the replay is running: set its moment before
     * each check; each look at a page within that check takes the next recorded look. One replay thread at a time.
     */
    static final class RecordedCheckVision implements VisionModelPort {
        private final Map<Integer, List<RecordedCheckAnswer>> byPage;
        private final Map<FinalPatternCheck.Moment, Integer> rounds = new java.util.EnumMap<>(FinalPatternCheck.Moment.class);
        private final Map<Integer, Integer> looks = new HashMap<>();
        private FinalPatternCheck.Moment moment = FinalPatternCheck.Moment.BEFORE_REVIEW;

        RecordedCheckVision(Map<Integer, List<RecordedCheckAnswer>> byPage) {
            this.byPage = byPage;
        }

        /** A new check at {@code moment} starts. */
        void moment(FinalPatternCheck.Moment moment) {
            this.moment = moment;
            rounds.merge(moment, 1, Integer::sum);
            looks.clear();
        }

        @Override
        public VisionPageResult read(com.securedoc.platform.application.port.out.PageImagePort.PageImage image, int page,
                                     java.util.Set<VisionPageResult.Kind> asked) {
            int look = looks.merge(page, 1, Integer::sum);
            VisionPageResult recorded = pick(byPage.get(page), moment, rounds.getOrDefault(moment, 1), look);
            return recorded == null ? VisionPageResult.notRead(page, null, "NOT_RECORDED") : recorded.onlyOf(asked);
        }
    }

    /** A value the final check held for a person: its page, kind and box (null for a whole page). Never the value. */
    record Hold(int page, String kind, double[] box) {
    }

    /** Every final-check hold in a bundle's file folder. */
    static List<Hold> holds(Path bundle) throws Exception {
        List<Hold> found = new ArrayList<>();
        if (!Files.isDirectory(bundle)) return found;
        for (Path trace : traces(bundle)) {
            JsonNode root = JSON.readTree(trace.toFile());
            for (JsonNode step : root.path("steps")) {
                if (!"finalCheck.held".equals(step.path("step").asString())) continue;
                JsonNode data = step.path("data");
                JsonNode b = data.path("box");
                found.add(new Hold(root.path("page").asInt(), data.path("kind").asString(null), b.isArray()
                        ? new double[] {b.get(0).asDouble(), b.get(1).asDouble(), b.get(2).asDouble(), b.get(3).asDouble()}
                        : null));
            }
        }
        return found;
    }

    /**
     * The recorded run's holds the replay did not make: none on the same page, of the same kind, whose box overlaps by
     * at least half of the smaller box (or, for a hold without a box, none of that kind on that page). The moment is not
     * compared: the replay checks before review as well as before keeping, so it may hold earlier than the run did.
     */
    static List<Hold> missingHolds(List<Hold> recorded, List<Hold> replayed) {
        return recorded.stream().filter(r -> replayed.stream().noneMatch(x -> x.page() == r.page()
                && java.util.Objects.equals(x.kind(), r.kind())
                && (r.box() == null || (x.box() != null && overlapsHalf(r.box(), x.box()))))).toList();
    }

    private static boolean overlapsHalf(double[] a, double[] b) {
        double w = Math.max(0, Math.min(a[0] + a[2], b[0] + b[2]) - Math.max(a[0], b[0]));
        double h = Math.max(0, Math.min(a[1] + a[3], b[1] + b[3]) - Math.max(a[1], b[1]));
        return w * h >= 0.5 * Math.min(a[2] * a[3], b[2] * b[3]);
    }

    /** The trace files of a bundle's file folder: its pages' and its document's. */
    private static List<Path> traces(Path bundle) throws Exception {
        try (Stream<Path> files = Files.walk(bundle, 2)) {
            return files.filter(f -> f.getFileName().toString().equals("trace.json")).sorted().toList();
        }
    }

    /** Every recorded step of one name in the bundle's pages and document folder (the first reading's, not the check's). */
    private static List<JsonNode> steps(Path answers, String name) throws Exception {
        List<JsonNode> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(answers, 2)) {
            for (Path trace : files.filter(f -> f.getFileName().toString().equals("trace.json")).toList()) {
                JsonNode root = JSON.readTree(trace.toFile());
                for (JsonNode step : root.path("steps")) {
                    if (name.equals(step.path("step").asString())) {
                        ((tools.jackson.databind.node.ObjectNode) step).put("page", root.path("page").asInt());
                        found.add(step);
                    }
                }
            }
        }
        return found;
    }

    private void fixture(String fileName, int pageCount) {
        pkg = DocumentPackage.create(tenantId, PackageType.MANUAL_UPLOAD, ActorId.of(UUID.randomUUID()),
                PackageMetadata.empty());
        List<Page> pages = new ArrayList<>();
        for (int p = 1; p <= pageCount; p++) pages.add(Page.of(p, 0, 0));
        document = Document.reconstitute(DocumentId.of(UUID.randomUUID()), tenantId, pkg.id(), FileName.of(fileName),
                MimeType.pdf(), pdf.length, Checksum.sha256("replay"), DocumentType.PDF, Instant.now(),
                DocumentStatus.DETECTING, pages, Instant.now());
        pkg.addDocument(document);
        pkg.submit();
        pkg.startProcessing();
        if (pkg.status() != PackageStatus.PROCESSING) throw new IllegalStateException("fixture not processing");
        original = Artifact.create(tenantId, document.id(), ArtifactType.ORIGINAL, MimeType.pdf(), pdf.length,
                Checksum.sha256("original"));
        original.markAvailable(ArtifactStorageReference.local("original.pdf"));
    }

    /** The product's reader, on the pages asked only. */
    private static final class OnlyPages implements TextExtractionPort {
        private final HybridPdfTextExtractionAdapter reader;
        private final Set<Integer> pages;

        OnlyPages(HybridPdfTextExtractionAdapter reader, Set<Integer> pages) {
            this.reader = reader;
            this.pages = pages;
        }

        private Set<Integer> asked(Set<Integer> wanted) {
            Set<Integer> s = new TreeSet<>(wanted == null ? pages : wanted);
            s.retainAll(pages);
            return s;
        }

        private TextExtractionOutput only(TextExtractionOutput out) {
            List<PageText> kept = out.pages().stream().filter(p -> pages.contains(p.pageNumber())).toList();
            return new TextExtractionOutput(kept, kept.stream().mapToLong(p -> p.text().length()).sum(),
                    out.hasEmbeddedText(), out.usedOcr());
        }

        @Override public TextExtractionOutput extract(InputStream content, String mimeType) {
            return reader.extractPages(content, mimeType, pages);
        }
        @Override public TextExtractionOutput extractPages(InputStream content, String mimeType, Set<Integer> wanted) {
            return reader.extractPages(content, mimeType, asked(wanted));
        }
        @Override public RoutedOutput extractRouted(InputStream content, String mimeType, Set<Integer> wanted,
                                                    double threshold) {
            return reader.extractRouted(content, mimeType, asked(wanted), threshold);
        }
        @Override public TextExtractionOutput extractReadable(InputStream content, String mimeType, Set<Integer> wanted) {
            return reader.extractReadable(content, mimeType, asked(wanted));
        }
        // Task 0194: the final check reads a picture page again by OCR, as the product does.
        @Override public TextExtractionOutput extractByOcr(InputStream content, String mimeType, Set<Integer> wanted) {
            return reader.extractByOcr(content, mimeType, asked(wanted));
        }
        @Override public TextExtractionOutput extractTextLayer(InputStream content, String mimeType) {
            return only(reader.extractTextLayer(content, mimeType));
        }
    }

    private final class Routes implements PageRouteRepository {
        @Override public void save(TenantId tenant, DocumentId documentId, List<PageRoute> found) {
            found.forEach(r -> routes.put(r.page(), r));
        }
        @Override public List<PageRoute> findByDocument(TenantId tenant, DocumentId documentId) {
            return routes.values().stream().sorted(java.util.Comparator.comparingInt(PageRoute::page)).toList();
        }
    }

    private final class Findings implements FindingRepository {
        // Task 0201: saving a finding again (the redaction service marks its findings redacted) replaces it.
        @Override public void save(Finding finding) {
            saved.removeIf(f -> f.id().equals(finding.id()));
            saved.add(finding);
        }
        @Override public void saveAll(List<Finding> findings) { findings.forEach(this::save); }
        @Override public Optional<Finding> findByIdAndTenantId(FindingId id, TenantId tenant) { return Optional.empty(); }
        @Override public List<Finding> findByDocumentIdAndTenantId(DocumentId documentId, TenantId tenant) {
            return List.copyOf(saved);
        }
        @Override public void deleteByDocumentIdAndTenantId(DocumentId documentId, TenantId tenant) { saved.clear(); }
    }

    private final class Policies implements TenantRedactionPolicyRepository {
        @Override public Optional<TenantRedactionPolicy> findByTenantId(TenantId tenant) { return Optional.of(policy); }
        @Override public void save(TenantRedactionPolicy p) { }
    }

    private final class Documents implements DocumentRepository {
        @Override public void save(Document d) { }
        @Override public Optional<Document> findByIdAndTenantId(DocumentId id, TenantId tenant) {
            return document.id().equals(id) ? Optional.of(document) : Optional.empty();
        }
        @Override public List<Document> findByPackageIdAndTenantId(PackageId packageId, TenantId tenant) {
            return List.of(document);
        }
    }

    private final class Packages implements PackageRepository {
        @Override public void save(DocumentPackage p) { }
        @Override public Optional<DocumentPackage> findByIdAndTenantId(PackageId id, TenantId tenant) {
            return pkg.id().equals(id) ? Optional.of(pkg) : Optional.empty();
        }
        @Override public List<DocumentPackage> findByTenantId(TenantId tenant, int offset, int limit) { return List.of(pkg); }
        @Override public Optional<DocumentPackage> findByTenantIdAndIntakeFingerprint(TenantId tenant, String fingerprint) {
            return Optional.empty();
        }
        @Override public List<DocumentPackage> findByStatus(PackageStatus status, int limit) { return List.of(); }
    }

    private final class Artifacts implements ArtifactRepository {
        @Override public void save(Artifact artifact) { }
        @Override public Optional<Artifact> findByIdAndTenantId(ArtifactId id, TenantId tenant) {
            return Optional.of(original);
        }
        @Override public List<Artifact> findByDocumentIdAndTenantId(DocumentId documentId, TenantId tenant) {
            return List.of(original);
        }
    }

    private final class Storage implements StoragePort {
        @Override public ArtifactStorageReference store(TenantId tenant, String path, InputStream content,
                                                        long sizeBytes, String mimeType) {
            // Task 0201: the finished file of the BEFORE_KEEPING run, kept in memory and written to the bundle.
            try {
                keptFile = content.readAllBytes();
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            return ArtifactStorageReference.local("kept.pdf");
        }
        @Override public InputStream retrieve(ArtifactStorageReference reference) {
            return new ByteArrayInputStream(pdf);
        }
        @Override public void delete(ArtifactStorageReference reference) { }
    }
}
