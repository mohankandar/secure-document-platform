package com.securedoc.platform.application.redaction.service;

import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.resilience.TechnicalFailureClassifier;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.in.RedactDocumentUseCase;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.ChecksumPort;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.DomainEventPublisher;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.PdfRedactionPort;
import com.securedoc.platform.application.port.out.RedactionVerificationPort;
import com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionOutput;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.processing.service.FailureReasonSanitizer;
import com.securedoc.platform.application.redaction.command.RedactDocumentCommand;
import com.securedoc.platform.application.redaction.result.RedactDocumentResult;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentStatus;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.event.RedactionCompletedEvent;
import com.securedoc.platform.domain.event.RedactionFailedEvent;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.MimeType;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Application service implementing document redaction.
 *
 * <p>Flow:
 * <ol>
 *   <li>Validate invariants (doc REDACTING, package PROCESSING)</li>
 *   <li>Require all DETECTED findings to be resolved by policy/review</li>
 *   <li>Build redaction targets from CONFIRMED findings only</li>
 *   <li>Allow zero targets to create a verified output while preserving untouched static pages</li>
 *   <li>Read original PDF via StoragePort</li>
 *   <li>Call PdfRedactionPort to permanently redact target pages while preserving safe untouched pages</li>
 *   <li>Verify redacted pages have no extractable text and every target is visually covered</li>
 *   <li>Store verified PDF as REDACTED artifact</li>
 *   <li>Complete document processing lifecycle (REDACTING→PROCESSED)</li>
 *   <li>Publish event and audit</li>
 * </ol>
 *
 * <p>Not in this list: the final check (and the optional second check) that read the finished file, and the run
 * before review (tasks 0083, 0099, 0119); the detection map, 05-redaction, describes them.
 *
 * <p>Never stores raw sensitive values in audit/outbox/events.
 */
public final class DocumentRedactionService implements RedactDocumentUseCase {

    private static final Logger log = LoggerFactory.getLogger(DocumentRedactionService.class);
    private static final ActorId SYSTEM_ACTOR = ActorId.of(UUID.fromString("00000000-0000-0000-0000-000000000000"));
    private static final String REDACTED_MIME_TYPE = "application/pdf";

    private final DocumentRepository documentRepository;
    private final PackageRepository packageRepository;
    private final ArtifactRepository artifactRepository;
    private final FindingRepository findingRepository;
    private final StoragePort storagePort;
    private final PdfRedactionPort pdfRedactionPort;
    private final RedactionVerificationPort redactionVerificationPort;
    private final ChecksumPort checksumPort;
    private final DomainEventPublisher eventPublisher;
    private final AuditService auditService;
    /** Task 0044; null in the pre-0044 constructor (image-only output, no value comparison). */
    private final TenantRedactionPolicyRepository policyRepository;
    private final TextExtractionPort textExtractionPort;
    private java.util.function.BooleanSupplier nonProductionOutput = () -> false;
    private com.securedoc.platform.application.licensing.UsageMeter usageMeter =
            com.securedoc.platform.application.licensing.UsageMeter.NONE;

    public DocumentRedactionService(DocumentRepository documentRepository,
                                     PackageRepository packageRepository,
                                     ArtifactRepository artifactRepository,
                                     FindingRepository findingRepository,
                                     StoragePort storagePort,
                                     PdfRedactionPort pdfRedactionPort,
                                     RedactionVerificationPort redactionVerificationPort,
                                     ChecksumPort checksumPort,
                                     DomainEventPublisher eventPublisher,
                                     AuditService auditService) {
        this(documentRepository, packageRepository, artifactRepository, findingRepository, storagePort,
                pdfRedactionPort, redactionVerificationPort, checksumPort, eventPublisher, auditService, null, null);
    }

    /**
     * Task 0044: with the entity's policy (for "searchable redacted pages") and the product's text extraction (to read
     * the values that were redacted, for the final check). Without them the service behaves as before task 0044:
     * image-only redacted pages and no value comparison.
     */
    public DocumentRedactionService(DocumentRepository documentRepository,
                                     PackageRepository packageRepository,
                                     ArtifactRepository artifactRepository,
                                     FindingRepository findingRepository,
                                     StoragePort storagePort,
                                     PdfRedactionPort pdfRedactionPort,
                                     RedactionVerificationPort redactionVerificationPort,
                                     ChecksumPort checksumPort,
                                     DomainEventPublisher eventPublisher,
                                     AuditService auditService,
                                     TenantRedactionPolicyRepository policyRepository,
                                     TextExtractionPort textExtractionPort) {
        this.policyRepository = policyRepository;
        this.textExtractionPort = textExtractionPort;
        this.documentRepository = Objects.requireNonNull(documentRepository);
        this.packageRepository = Objects.requireNonNull(packageRepository);
        this.artifactRepository = Objects.requireNonNull(artifactRepository);
        this.findingRepository = Objects.requireNonNull(findingRepository);
        this.storagePort = Objects.requireNonNull(storagePort);
        this.pdfRedactionPort = Objects.requireNonNull(pdfRedactionPort);
        this.redactionVerificationPort = Objects.requireNonNull(redactionVerificationPort);
        this.checksumPort = Objects.requireNonNull(checksumPort);
        this.eventPublisher = Objects.requireNonNull(eventPublisher);
        this.auditService = Objects.requireNonNull(auditService);
    }

    /** Task 0057: the same service marking its outputs while {@code nonProduction} says the licence is for tests. */
    public DocumentRedactionService withNonProductionMark(java.util.function.BooleanSupplier nonProduction) {
        this.nonProductionOutput = Objects.requireNonNull(nonProduction);
        return this;
    }

    /** Task 0343a: stamps the test mark last, under a licence for tests, and checks it added only the mark. */
    private com.securedoc.platform.application.port.out.TestMarkPort testMark;

    /** Task 0343a: see {@link #stampTestMark}. Required while the licence is one for tests (fail closed without it). */
    public DocumentRedactionService withTestMark(com.securedoc.platform.application.port.out.TestMarkPort port) {
        this.testMark = Objects.requireNonNull(port);
        return this;
    }

    /** Task 0057: the same service counting each document's pages for the licence. */
    public DocumentRedactionService withUsageMeter(com.securedoc.platform.application.licensing.UsageMeter meter) {
        this.usageMeter = Objects.requireNonNull(meter);
        return this;
    }

    private com.securedoc.platform.application.secondcheck.SecondCheck secondCheck;
    private com.securedoc.platform.application.secondcheck.FinalPatternCheck finalCheck;

    private boolean evidenceRecord;

    /**
     * Task 0318: the same service giving each page check and value left behind it saves an evidence record
     * ({@code securedoc.detection.evidence-record.enabled}). Off: they are saved as before, with no record.
     */
    public DocumentRedactionService withEvidenceRecord(boolean on) {
        this.evidenceRecord = on;
        return this;
    }

    /** Task 0316 (LV-077): where the pages read clean before review are kept; null while the switch is off. */
    private com.securedoc.platform.application.port.out.BeforeReviewReadings beforeReviewReadings;

    /**
     * Task 0316 (LV-077, owner 9 Dec 15:47; {@code securedoc.redaction.before-review-reading.enabled}): one Review stop per
     * case. A picture page the final check read clean before review, unchanged since and with no burned box, is not read
     * again after the review. Null: off, every page nobody looked at is read again as before.
     */
    public DocumentRedactionService withBeforeReviewReadings(
            com.securedoc.platform.application.port.out.BeforeReviewReadings readings) {
        this.beforeReviewReadings = readings;
        return this;
    }

    /** Task 0099: the same service with the final pattern check of the finished file, for every entity. */
    public DocumentRedactionService withFinalCheck(com.securedoc.platform.application.secondcheck.FinalPatternCheck check) {
        this.finalCheck = Objects.requireNonNull(check);
        return this;
    }

    /** Task 0083: the same service with the second check, for entities that switched it on. */
    public DocumentRedactionService withSecondCheck(com.securedoc.platform.application.secondcheck.SecondCheck check) {
        this.secondCheck = Objects.requireNonNull(check);
        return this;
    }

    private com.securedoc.platform.application.reading.ReadingEngine findReading =
            com.securedoc.platform.application.reading.ReadingEngine.STANDARD;

    /**
     * Task 0228 (design chat 5 Dec 15:45; a 0218 bug): the platform's reading, the one Find took each finding's offsets
     * from. The values the covers remove are read again with it, so the offsets point into the same text; the burn check
     * and the final check keep the standard reading whatever this is.
     */
    public DocumentRedactionService withFindReading(com.securedoc.platform.application.reading.ReadingEngine engine) {
        this.findReading = Objects.requireNonNull(engine);
        return this;
    }

    /** Where each page of the original was read once and kept; null: the pages are read here, as before. */
    private com.securedoc.platform.application.reading.PageReadingFiles savedReadings;

    /**
     * The original's pages are taken from the reading kept when the document was read
     * ({@code securedoc.reading.saved.enabled}), so the values compared are the ones Find saw. A page with no usable
     * reading is read here with Find's reading, as before, and logged READING_READ_AGAIN. Never used for the finished
     * file: the burn check and the final check read it themselves.
     */
    public DocumentRedactionService withSavedReadings(com.securedoc.platform.application.reading.PageReadingFiles readings) {
        this.savedReadings = readings;
        return this;
    }

    /** These pages of the original with Find's reading: kept readings first, the rest read now. */
    private java.util.Map<Integer, TextExtractionPort.PageText> originalPagesAsFound(Artifact originalArtifact,
                                                                                    java.util.Set<Integer> pageNumbers) {
        java.util.Map<Integer, TextExtractionPort.PageText> pages = new java.util.HashMap<>();
        java.util.Set<Integer> missing = new java.util.TreeSet<>(pageNumbers);
        if (savedReadings != null) {
            try {
                savedReadings.kept(originalArtifact.tenantId(), originalArtifact.documentId(), pageNumbers)
                        .forEach((page, reading) -> pages.put(page, reading.text()));
            } catch (RuntimeException refused) {
                log.warn("READING_REFUSED document={} pages={} reasonCode={}", originalArtifact.documentId(),
                        pageNumbers.size(), refused.getClass().getSimpleName());
                pages.clear();
                savedReadings.keptEach(originalArtifact.tenantId(), originalArtifact.documentId(), pageNumbers)
                        .forEach((page, reading) -> pages.put(page, reading.text()));
            }
            missing.removeAll(pages.keySet());
            if (!missing.isEmpty()) {
                log.info("READING_READ_AGAIN document={} pages={}", originalArtifact.documentId(), missing.size());
            }
        }
        if (missing.isEmpty()) return pages;
        InputStream original = storagePort.retrieve(originalArtifact.storageReference());
        TextExtractionPort.TextExtractionOutput extracted;
        try {
            InputStream from = original;
            extracted = com.securedoc.platform.application.reading.ReadingScope.using(findReading,
                    () -> textExtractionPort.extractReadable(from, REDACTED_MIME_TYPE, missing));
        } finally {
            closeQuietly(original);
        }
        for (TextExtractionPort.PageText page : extracted.pages()) pages.put(page.pageNumber(), page);
        return pages;
    }

    /** Task 0323: the zone check's switches, as detection reads them (both default off). */
    private boolean mrzCheck;
    private boolean mrzOcrTolerant;

    /**
     * Task 0323 (owner's test 9 Dec, TS-530781): with the machine-readable zone check on
     * ({@code securedoc.detection.mrz-check.enabled}, and its OCR-tolerant reading), each cover of a value standing in a
     * confirmed zone of the original page carries that zone's known lines ({@code MrzZone.knownLines}), so the final
     * check can tell an item on the zone's other positions (expiry, nationality, check digits, fillers) from a value.
     */
    private boolean zoneRowGuard;

    /**
     * Task 0390 (design chat 13 Dec 22:37; {@code securedoc.redaction.zone-row-guard.enabled}, default off): a zone's
     * document-number field is marked covered in its known lines only when a confirmed finding on the page reaches it.
     * Off: always marked, as before.
     */
    public DocumentRedactionService withZoneRowGuard(boolean on) {
        this.zoneRowGuard = on;
        return this;
    }

    public DocumentRedactionService withMrzZone(boolean check, boolean ocrTolerant) {
        this.mrzCheck = check;
        this.mrzOcrTolerant = ocrTolerant;
        return this;
    }

    private com.securedoc.platform.application.port.out.TurnedLinesPort turnedLines;

    /**
     * Task 0328 (R1/R3; design chat 10 Dec 09:40): the turned lines of the original's covered pages, read as the final
     * check reads a burned page; a turned run equal to a value covered on its page is covered too. Null (the switch
     * {@code securedoc.redaction.turned-line-copies.enabled} off, the default): nothing is read or added, as before.
     */
    public DocumentRedactionService withTurnedLines(com.securedoc.platform.application.port.out.TurnedLinesPort port) {
        this.turnedLines = port;
        return this;
    }

    /**
     * Task 0328: {@code targets} and a cover over each turned run equal to a value covered on its page. Only pages with
     * a covered value are read. A reading that fails adds nothing (the final check still reads the finished page).
     */
    private List<RedactionTarget> withTurnedLineCopies(Artifact original, List<RedactionTarget> targets,
                                                       java.util.Map<Finding, FoundValue> values,
                                                       RedactDocumentCommand command, String moment) {
        if (turnedLines == null || targets.isEmpty() || values.isEmpty()) return targets;
        java.util.Map<Integer, java.util.Set<String>> byPage = new java.util.TreeMap<>();
        values.forEach((finding, value) -> byPage.computeIfAbsent(finding.location().pageNumber(),
                k -> new java.util.HashSet<>()).add(value.raw()));
        long started = System.nanoTime();
        java.util.Map<Integer, List<List<com.securedoc.platform.application.port.out.TurnedLinesPort.Word>>> lines;
        try (InputStream in = storagePort.retrieve(original.storageReference())) {
            lines = turnedLines.turnedLines(in, byPage.keySet());
        } catch (Exception failure) {
            if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Interrupted", failure);
            log.warn("TURNED_LINE_COPIES_NOT_READ document={} package={} moment={} type={}", command.documentId(),
                    command.packageId(), moment, failure.getClass().getSimpleName());
            return targets;
        }
        List<RedactionTarget> added = TurnedLineCopies.covers(lines, byPage, targets);
        log.info("TURNED_LINE_COPIES document={} package={} moment={} pagesRead={} pagesWithTurnedLines={} added={} durationMs={}",
                command.documentId(), command.packageId(), moment, byPage.size(), lines.size(), added.size(),
                (System.nanoTime() - started) / 1_000_000);
        if (added.isEmpty()) return targets;
        List<RedactionTarget> all = new ArrayList<>(targets);
        all.addAll(added);
        return List.copyOf(all);
    }

    /** Task 0395 (group A): whether exact copies of covered values are covered on their page (default off). */
    private boolean samePageCopies;

    /** T37: whether a card cover along a sloping line is turned with it (default off). */
    private boolean turnedCardCovers;

    /**
     * T37, turned covers (design chat 14 Dec 19:27; {@code securedoc.redaction.turned-card-covers.enabled}, default
     * off): a vision cover that removes a card number in full, whose own groups on the page's reading lie along a slope
     * ({@link TurnedCardCovers}), is burnt as a rectangle along that slope instead of its upright box, so the line under
     * a tilted card stays readable. Every check that asks whether something lies under a cover asks the turned shape.
     */
    public DocumentRedactionService withTurnedCardCovers(boolean on) {
        this.turnedCardCovers = on;
        return this;
    }

    /**
     * T37: {@code targets} (one per boxed finding, in order) with each vision card cover that {@link TurnedCardCovers}
     * turns replaced by its turned shape. The pages are read with Find's reading, the words the cover was placed on. A
     * reading that fails turns nothing: the covers stay upright, as before.
     */
    private List<RedactionTarget> withTurnedCardCovers(Artifact original, List<Finding> findings,
                                                       List<RedactionTarget> targets, RedactDocumentCommand command,
                                                       String moment) {
        if (!turnedCardCovers || textExtractionPort == null || targets.isEmpty()) return targets;
        List<Finding> boxed = findings.stream().filter(f -> f.location().hasBoundingBox()).toList();
        if (boxed.size() != targets.size()) return targets;
        java.util.Set<Integer> pages = new java.util.TreeSet<>();
        for (int n = 0; n < boxed.size(); n++) {
            if (turnable(boxed.get(n), targets.get(n))) pages.add(targets.get(n).pageNumber());
        }
        if (pages.isEmpty()) return targets;
        java.util.Map<Integer, TextExtractionPort.PageText> read;
        try {
            read = originalPagesAsFound(original, pages);
        } catch (Exception failure) {
            if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Interrupted", failure);
            log.warn("TURNED_CARD_COVERS_NOT_READ document={} package={} moment={} type={}", command.documentId(),
                    command.packageId(), moment, failure.getClass().getSimpleName());
            return targets;
        }
        List<RedactionTarget> out = new ArrayList<>(targets);
        int turned = 0;
        for (int n = 0; n < boxed.size(); n++) {
            RedactionTarget t = targets.get(n);
            if (!turnable(boxed.get(n), t)) continue;
            var shape = TurnedCardCovers.shape(read.get(t.pageNumber()), t);
            if (shape.isEmpty()) continue;
            out.set(n, t.turnedTo(shape.get().quad()));
            turned++;
            if (com.securedoc.platform.application.debug.DebugTrace.on()) {
                com.securedoc.platform.application.debug.DebugTrace.record(t.pageNumber(), "redaction.turnedCover",
                        com.securedoc.platform.application.debug.DebugTrace.data("moment", moment, "degrees",
                                Math.round(shape.get().degrees() * 10) / 10.0, "groups", shape.get().groups()));
            }
        }
        log.info("TURNED_CARD_COVERS document={} package={} moment={} pagesRead={} turned={}", command.documentId(),
                command.packageId(), moment, read.size(), turned);
        return List.copyOf(out);
    }

    /** T37: a vision cover that removes a card number in full. */
    private static boolean turnable(Finding finding, RedactionTarget target) {
        return finding.entityType() == com.securedoc.platform.domain.finding.EntityType.CREDIT_CARD_NUMBER
                && target.kept() == null && !target.isTurned() && finding.detectorSource() != null
                && finding.detectorSource().detectorName() != null
                && finding.detectorSource().detectorName().startsWith("vision");
    }

    /**
     * Owner guardrail 14 Dec 15:52 (partial-page hold; design chat 15:59): after review, the final check reads every
     * page of the document before it is kept ({@code securedoc.redaction.final-check-every-page.enabled}, default off).
     * The pages read clean before review (task 0316) are then not taken as read; the final check itself reads the pages
     * a person finished again ({@link com.securedoc.platform.application.secondcheck.FinalPatternCheck#withEveryPage}).
     */
    private boolean finalCheckEveryPage;

    public DocumentRedactionService withFinalCheckEveryPage(boolean on) {
        this.finalCheckEveryPage = on;
        return this;
    }

    /**
     * Task 0395 (group A; design chat 14 Dec 02:00): the original's covered pages read again with the standard reading,
     * the one the check of the redacted copy reads with, and a run of words equal to a value covered on its page covered
     * too ({@code securedoc.redaction.same-page-copies.enabled}, default off). Catches a printed copy the platform's
     * reading left out (a margin line), which the check would otherwise find and stop the case on. Only the same value,
     * only on a page where it is covered already; the check runs after, unchanged, and still has the last word.
     */
    public DocumentRedactionService withSamePageCopies(boolean on) {
        this.samePageCopies = on;
        return this;
    }

    /**
     * Task 0395 (group A): {@code targets} and a cover over each run of the standard reading's words equal to a value
     * covered on its page ({@link SamePageCopies#covers}: across lines, as the check finds a value). A reading that fails adds nothing (the
     * check still reads the finished page).
     */
    private List<RedactionTarget> withSamePageCopies(Artifact original, List<RedactionTarget> targets,
                                                     java.util.Map<Finding, FoundValue> values,
                                                     RedactDocumentCommand command, String moment) {
        if (!samePageCopies || textExtractionPort == null || targets.isEmpty() || values.isEmpty()) return targets;
        java.util.Map<Integer, java.util.Set<String>> byPage = new java.util.TreeMap<>();
        values.forEach((finding, value) -> byPage.computeIfAbsent(finding.location().pageNumber(),
                k -> new java.util.HashSet<>()).add(value.raw()));
        long started = System.nanoTime();
        TextExtractionPort.TextExtractionOutput extracted;
        try (InputStream in = storagePort.retrieve(original.storageReference())) {
            extracted = com.securedoc.platform.application.reading.ReadingScope.standard(
                    () -> textExtractionPort.extractReadable(in, REDACTED_MIME_TYPE, byPage.keySet()));
        } catch (Exception failure) {
            if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Interrupted", failure);
            log.warn("SAME_PAGE_COPIES_NOT_READ document={} package={} moment={} type={}", command.documentId(),
                    command.packageId(), moment, failure.getClass().getSimpleName());
            return targets;
        }
        java.util.Map<Integer, List<List<com.securedoc.platform.application.port.out.TurnedLinesPort.Word>>> lines =
                new java.util.TreeMap<>();
        for (TextExtractionPort.PageText page : extracted.pages()) {
            if (byPage.containsKey(page.pageNumber())) lines.put(page.pageNumber(), SamePageCopies.lines(page));
        }
        // Owner 14 Dec 07:35: a copy of a value whose cover keeps its last four keeps the same four (SamePageCopies).
        java.util.Map<String, PdfRedactionPort.KeptDigits> keptByValue = new java.util.HashMap<>();
        for (RedactionTarget t : targets) {
            if (t.kept() != null && t.covered() != null) {
                keptByValue.putIfAbsent(RedactedValues.comparable(t.covered().toCompare()), t.kept());
            }
        }
        SamePageCopies.Copies copies = SamePageCopies.covers(lines, byPage, targets, keptByValue);
        List<RedactionTarget> added = copies.added();
        log.info("SAME_PAGE_COPIES document={} package={} moment={} pagesRead={} added={} keptLastFour={}"
                        + " keptNotPlaced={} durationMs={}",
                command.documentId(), command.packageId(), moment, lines.size(), added.size(),
                added.stream().filter(t -> t.kept() != null).count(), copies.keptNotPlaced(),
                (System.nanoTime() - started) / 1_000_000);
        if (added.isEmpty()) return targets;
        List<RedactionTarget> all = new ArrayList<>(targets);
        all.addAll(added);
        return List.copyOf(all);
    }

    private com.securedoc.platform.application.port.out.AuditQueryPort personDecisions;

    /** Task 0119: where the decisions a person made in Review are read from (the audit trail). */
    public DocumentRedactionService withPersonDecisions(com.securedoc.platform.application.port.out.AuditQueryPort port) {
        this.personDecisions = Objects.requireNonNull(port);
        return this;
    }

    /**
     * Task 0119 (owner, 2026-11-27 23:21): the pages a person has seen and finished in this case, whatever they were
     * shown for: a finding they confirmed, dismissed or placed, a box they drew, a page they checked. Without the
     * decisions only the boxes a person placed and the pages they checked count (fewer pages: the safe side).
     */
    java.util.Set<Integer> finishedByAPerson(TenantId tenantId, PackageId packageId, List<Finding> findings) {
        java.util.Set<String> decided = personDecisions == null ? java.util.Set.of()
                : personDecisions.findingsDecidedByAPerson(tenantId, packageId.value().toString());
        java.util.Set<Integer> pages = new java.util.TreeSet<>();
        for (Finding finding : findings) {
            if (finding.status() == FindingStatus.DETECTED) continue;
            // Task 0225 (ii): a dismissed "not placed" page check does not finish its page; the re-read still runs.
            if (com.securedoc.platform.application.secondcheck.NotPlacedPageCheck.is(finding)) continue;
            boolean byAPerson = decided.contains(finding.id().value().toString())
                    || (finding.placement() != null && finding.placement().placedBy() != null)
                    || (finding.entityType() == com.securedoc.platform.domain.finding.EntityType.UNREAD_PAGE
                            && finding.status() == FindingStatus.DISMISSED && !finding.location().hasBoundingBox());
            if (byAPerson) pages.add(finding.location().pageNumber());
        }
        return pages;
    }

    /**
     * Task 0119 (owner: one review stop per case). Before a document's case stops for a person, the final check (and the
     * second check, where the entity has it on) runs on a trial file in which the findings still waiting for a person
     * are covered as proposed. What they still find goes to the same review as a page to check. Nothing is kept, and
     * the document stays REDACTING. The checks run again on the finished file after the review (only where no person
     * looked, for the re-read). A failure here sends nothing to a person and stops nothing: the checks after the review
     * still decide. True when pages were added for a person.
     */
    @Override
    public boolean checkBeforeReview(RedactDocumentCommand command) {
        try {
            return pagesBeforeReview(command);
        } catch (RuntimeException failure) {
            if (Thread.currentThread().isInterrupted()) throw failure;
            log.warn("DOCUMENT_CHECK_BEFORE_REVIEW_SKIPPED document={} package={} type={}", command.documentId(),
                    command.packageId(), failure.getClass().getSimpleName());
            return false;
        }
    }

    private boolean pagesBeforeReview(RedactDocumentCommand command) {
        if (finalCheck == null) return false;
        Document document = documentRepository.findByIdAndTenantId(command.documentId(), command.tenantId())
                .orElse(null);
        if (document == null || document.status() != DocumentStatus.REDACTING
                || !document.packageId().equals(command.packageId())) return false;
        List<Finding> findings = findingRepository.findByDocumentIdAndTenantId(command.documentId(), command.tenantId());
        List<Finding> waiting = findings.stream().filter(f -> f.status() == FindingStatus.DETECTED).toList();
        if (waiting.isEmpty()) return false;
        Artifact original = artifactRepository.findByDocumentIdAndTenantId(document.id(), command.tenantId()).stream()
                .filter(a -> a.artifactType() == ArtifactType.ORIGINAL && a.isAvailable()).findFirst().orElse(null);
        if (original == null) return false;
        TenantRedactionPolicy policy = policyRepository == null ? null
                : policyRepository.findByTenantId(command.tenantId()).orElse(null);
        if (policy == null) policy = TenantRedactionPolicy.defaults(command.tenantId());

        // As proposed: the confirmed findings and the waiting ones that have a place.
        List<Finding> proposed = findings.stream().filter(f -> f.status() == FindingStatus.CONFIRMED
                || (f.status() == FindingStatus.DETECTED && f.entityType()
                        != com.securedoc.platform.domain.finding.EntityType.UNREAD_PAGE)).toList();
        List<Finding> placed = proposed.stream().filter(f -> f.location().hasBoundingBox()).toList();
        java.util.Map<Finding, FoundValue> placedValues = readFoundValues(original, placed, policy.enabledEntityTypes());
        // Task 0328: and the turned copies of the values as proposed.
        // Task 0395 (group A): and each exact copy of a value as proposed, on its page, in the check's reading.
        // T37: a card cover along a sloping line is turned with it (off by default).
        List<RedactionTarget> fromFindings = withTurnedCardCovers(original, placed, withCoveredCharacters(placed,
                keepLastFour(placed, buildRedactionTargets(placed), placedValues), placedValues), command,
                "BEFORE_REVIEW");
        List<RedactionTarget> withTurned = withTurnedLineCopies(original, fromFindings, placedValues, command,
                "BEFORE_REVIEW");
        List<RedactionTarget> targets = withSamePageCopies(original, withTurned, placedValues, command, "BEFORE_REVIEW");
        traceTargets("BEFORE_REVIEW", placed, fromFindings, withTurned, targets);
        List<Finding> dismissed = findings.stream().filter(f -> f.status() == FindingStatus.DISMISSED).toList();
        List<String> keptByAPerson = readFoundValues(original, dismissed.stream()
                .filter(f -> f.location().endOffset() > f.location().startOffset()).toList())
                .values().stream().map(FoundValue::raw).toList();
        java.util.Set<Integer> seen = new java.util.TreeSet<>(finishedByAPerson(command.tenantId(),
                command.packageId(), findings));
        waiting.forEach(f -> seen.add(f.location().pageNumber()));

        RedactionOutput trial;
        // Task 0316: the trial file is made as the finished file is, so an unchanged page has the same image in both. The
        // trial is never kept. Task 0343a: neither carries the test mark, so no check ever reads it.
        InputStream pdfContent = storagePort.retrieve(original.storageReference());
        try {
            trial = pdfRedactionPort.redact(pdfContent, targets,
                    new PdfRedactionPort.RedactionOptions(policy.searchableRedactedPages(), false));
        } finally {
            closeQuietly(pdfContent);
        }
        java.util.Map<Integer, com.securedoc.platform.domain.vision.VisionPageResult> readings =
                new java.util.concurrent.ConcurrentHashMap<>();
        List<Finding> toCheck = new ArrayList<>();
        try (var content = trial.redactedPdfContent()) {
            final List<RedactionTarget> trialTargets = targets;
            final TenantRedactionPolicy trialPolicy = policy;
            // Check 1 cause 2 (switch final-cover-spends): the check knows the find step's covers by kind.
            var result = com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.withCovers(
                    coversForFinalCheck(placed), () -> finalCheck.run(command.tenantId(), command.documentId(),
                    trialPolicy, content::openStream, trialTargets,
                    dismissed, keptByAPerson, seen, waiting,
                    com.securedoc.platform.application.secondcheck.FinalPatternCheck.Moment.BEFORE_REVIEW, readings,
                    () -> ssnDigits(original, findings), pages -> originalPages(original, pages),
                    () -> releasedValues(command.tenantId(), command.documentId(), original)));
            auditService.recordSuccess(command.tenantId(), SYSTEM_ACTOR, AuditAction.DOCUMENT_FINAL_CHECK, "Document",
                    command.documentId().toString(), command.packageId(), command.correlationId(),
                    "Before review: " + result.auditDetail());
            toCheck.addAll(result.pagesToCheck());
            if (policy.secondCheck() && secondCheck != null) {
                var second = secondCheck.run(command.tenantId(), command.documentId(), policy, content::openStream,
                        targets, dismissed, keptByAPerson, seen, readings);
                auditService.recordSuccess(command.tenantId(), SYSTEM_ACTOR, AuditAction.DOCUMENT_SECOND_CHECK,
                        "Document", command.documentId().toString(), command.packageId(), command.correlationId(),
                        "Before review: " + second.auditDetail());
                toCheck.addAll(second.pagesToCheck());
            }
            keepCleanPages(command, result, toCheck, targets, content::openStream);
        }
        // A page already waiting for a person with a check of the same kind is not added twice (a job run again).
        // Task 0165: a value the final check holds with its box is the same when its kind and box are.
        java.util.Set<String> held = findings.stream().filter(f -> f.status() == FindingStatus.DETECTED
                        && f.detectorSource() != null
                        && (f.entityType() == com.securedoc.platform.domain.finding.EntityType.UNREAD_PAGE
                                || com.securedoc.platform.application.secondcheck.FinalPatternCheck.SOURCE.equals(
                                        f.detectorSource().detectorName())))
                .map(DocumentRedactionService::heldKey)
                .collect(java.util.stream.Collectors.toSet());
        List<Finding> added = toCheck.stream().filter(f -> !held.contains(heldKey(f))).toList();
        if (added.isEmpty()) return false;
        pageChecks(added);
        findingRepository.saveAll(added);
        log.info("DOCUMENT_CHECK_BEFORE_REVIEW_ADDED document={} package={} pagesToCheck={}", command.documentId(),
                command.packageId(), added.size());
        return true;
    }

    /**
     * Task 0316: stores the pages read clean on the trial file (no hold by either check, no box on them), each with its
     * image fingerprint. A failure stores nothing new and only means those pages are read again after the review.
     */
    private void keepCleanPages(RedactDocumentCommand command,
                                com.securedoc.platform.application.secondcheck.FinalPatternCheck.Result result,
                                List<Finding> toCheck, List<RedactionTarget> targets,
                                com.securedoc.platform.application.secondcheck.SecondCheck.Finished trialFile) {
        if (beforeReviewReadings == null) return;
        try {
            java.util.Set<Integer> clean = new java.util.TreeSet<>(result.readClean());
            toCheck.forEach(f -> clean.remove(f.location().pageNumber()));
            targets.forEach(t -> clean.remove(t.pageNumber()));
            java.util.Map<Integer, String> fingerprints = finalCheck.imageFingerprints(trialFile, clean);
            beforeReviewReadings.replace(command.tenantId(), command.documentId(), fingerprints, java.time.Instant.now());
            log.info("BEFORE_REVIEW_PAGES_READ_CLEAN document={} package={} pages={}", command.documentId(),
                    command.packageId(), fingerprints.size());
        } catch (RuntimeException notKept) {
            if (Thread.currentThread().isInterrupted()) throw notKept;
            log.warn("BEFORE_REVIEW_PAGES_NOT_KEPT document={} package={} type={}", command.documentId(),
                    command.packageId(), notKept.getClass().getSimpleName());
        }
    }

    /**
     * Task 0316: the pages read clean before review that are unchanged in the finished file: no burned box on them and
     * the same image fingerprint. Anything missing, unreadable or different: not among them (the page is read again).
     */
    java.util.Set<Integer> unchangedCleanPages(RedactDocumentCommand command, List<RedactionTarget> targets,
                                               com.securedoc.platform.application.secondcheck.SecondCheck.Finished file) {
        if (beforeReviewReadings == null || finalCheck == null) return java.util.Set.of();
        try {
            java.util.Map<Integer, String> stored = beforeReviewReadings.cleanPages(command.tenantId(), command.documentId());
            java.util.Set<Integer> candidates = new java.util.TreeSet<>(stored.keySet());
            targets.forEach(t -> candidates.remove(t.pageNumber()));
            if (candidates.isEmpty()) return java.util.Set.of();
            java.util.Map<Integer, String> now = finalCheck.imageFingerprints(file, candidates);
            java.util.Set<Integer> same = new java.util.TreeSet<>();
            for (int page : candidates) {
                String before = stored.get(page);
                if (before != null && !before.isBlank() && before.equals(now.get(page))) same.add(page);
            }
            log.info("BEFORE_REVIEW_PAGES_REUSED document={} package={} stored={} unchanged={}", command.documentId(),
                    command.packageId(), stored.size(), same.size());
            return same;
        } catch (RuntimeException unreadable) {
            if (Thread.currentThread().isInterrupted()) throw unreadable;
            log.warn("BEFORE_REVIEW_PAGES_NOT_READ document={} package={} type={}", command.documentId(),
                    command.packageId(), unreadable.getClass().getSimpleName());
            return java.util.Set.of();
        }
    }

    @Override
    public RedactDocumentResult execute(RedactDocumentCommand command) {
        Objects.requireNonNull(command, "Command must not be null");

        CorrelationId correlationId = command.correlationId();

        try {
            return doRedaction(command, correlationId);
        } catch (ValidationException | NotFoundException e) {
            // Precondition failures — do not mark document failed, just rethrow
            throw e;
        } catch (Exception e) {
            handleFailure(command, correlationId, e);
            throw e;
        }
    }

    private RedactDocumentResult doRedaction(RedactDocumentCommand command, CorrelationId correlationId) {
        long startedNanos = System.nanoTime();
        // 1. Load and validate document
        Document document = documentRepository
                .findByIdAndTenantId(command.documentId(), command.tenantId())
                .orElseThrow(() -> new NotFoundException("Document", command.documentId().toString()));

        // 2. Verify document belongs to the specified package
        if (!document.packageId().equals(command.packageId())) {
            throw new ValidationException(LvErrorCode.PRC_009, "Document does not belong to the specified package");
        }

        // 3. Verify parent package is in a valid processing state
        DocumentPackage parentPackage = packageRepository
                .findByIdAndTenantId(command.packageId(), command.tenantId())
                .orElseThrow(() -> new NotFoundException("DocumentPackage", command.packageId().toString()));

        if (parentPackage.status() != PackageStatus.PROCESSING
                && parentPackage.status() != PackageStatus.PENDING_REVIEW
                && parentPackage.status() != PackageStatus.IN_REVIEW) {
            throw new ValidationException(LvErrorCode.PRC_009, "Package is not in a valid status for redaction");
        }

        // 4. Verify document is in REDACTING status
        if (document.status() != DocumentStatus.REDACTING) {
            throw new ValidationException(LvErrorCode.PRC_009, "Document is not in REDACTING status");
        }

        // 5. Load findings for this document (tenant-scoped). DETECTED means human review is
        //    still required; never sweep a low-confidence finding into automatic redaction.
        List<Finding> allFindings = findingRepository.findByDocumentIdAndTenantId(
                command.documentId(), command.tenantId());

        boolean hasUnreviewedFindings = allFindings.stream()
                .anyMatch(f -> f.status() == FindingStatus.DETECTED);
        if (hasUnreviewedFindings) {
            throw new ValidationException(LvErrorCode.REV_003, "Document has findings that still require review");
        }

        List<Finding> confirmedFindings = allFindings.stream()
                .filter(f -> f.status() == FindingStatus.CONFIRMED)
                .toList();

        // 6. Every confirmed finding must have a trusted location. Zero confirmed findings is
        //    valid: the engine still creates a verified output artifact.
        boolean allHaveBounds = confirmedFindings.stream()
                .allMatch(f -> f.location().hasBoundingBox());
        if (!allHaveBounds) {
            // Fail closed (unchanged). Task 0023 C3 (#137): thrown as a typed failure so the caller
            // records a Support incident with the code, instead of a silent document failure.
            throw redactionSafetyFailure(TechnicalFailureCode.REDACTION_LOCATION_MISSING,
                    "Redaction location could not be determined");
        }


        // 7. Load original artifact
        Artifact originalArtifact = artifactRepository
                .findByDocumentIdAndTenantId(document.id(), command.tenantId())
                .stream()
                .filter(a -> a.artifactType() == ArtifactType.ORIGINAL && a.isAvailable())
                .findFirst()
                // Task 0026 (#363): the original is missing from storage, LV-PRC-007.
                .orElseThrow(() -> new NotFoundException("Original artifact for document",
                        command.documentId().toString(), com.securedoc.platform.domain.error.LvErrorCode.PRC_007));

        // Task 0044: the entity's output choice, and the values that were redacted (in memory only, for the final check).
        boolean searchable = policyRepository != null && policyRepository.findByTenantId(command.tenantId())
                .map(TenantRedactionPolicy::searchableRedactedPages).orElse(true);
        // Task 0390 (C's review 22:53): the kinds on decide whether a zone's number counts as covered; none known: it does.
        java.util.Set<com.securedoc.platform.domain.finding.EntityType> kindsOn = policyRepository == null ? null
                : policyRepository.findByTenantId(command.tenantId()).map(TenantRedactionPolicy::enabledEntityTypes)
                .orElse(null);
        java.util.Map<Finding, FoundValue> foundValues = readFoundValues(originalArtifact, confirmedFindings, kindsOn);
        // Task 0165 (LV-RED-005 names what it found): each value labelled with its kind and page, codes only.
        java.util.Map<String, String> labelled = new java.util.LinkedHashMap<>();
        foundValues.forEach((finding, value) -> labelled.putIfAbsent(value.raw(),
                finding.entityType().name() + "@p" + finding.location().pageNumber()));
        RedactedValues redactedValues = RedactedValues.labelled(labelled);

        // 8. Build targets only from policy-confirmed findings (task 0062: with the last four digits where they stay).
        // Task 0328: and a cover over each turned copy of a covered value.
        // Task 0395 (group A): and a cover over each exact copy of a covered value on its page, in the check's reading.
        // T37: a card cover along a sloping line is turned with it (off by default).
        List<RedactionTarget> fromFindings = withTurnedCardCovers(originalArtifact, confirmedFindings,
                withCoveredCharacters(confirmedFindings, keepLastFour(confirmedFindings,
                        buildRedactionTargets(confirmedFindings), foundValues), foundValues), command, "FINAL");
        List<RedactionTarget> withTurned = withTurnedLineCopies(originalArtifact, fromFindings, foundValues, command,
                "FINAL");
        List<RedactionTarget> targets = withSamePageCopies(originalArtifact, withTurned, foundValues, command, "FINAL");
        traceTargets("FINAL", confirmedFindings, fromFindings, withTurned, targets);
        long keptLastFour = targets.stream().filter(t -> t.kept() != null).count();

        // Task 0057: under a licence for tests the output is marked. Asked before anything is made; a licence that was
        // never readable stops the document here. Task 0343a (owner 12 Dec 14:00): the mark is stamped last, after every
        // check has read the copy without it, so a test result is the production result.
        boolean marked = nonProductionOutput.getAsBoolean();

        // 9. Read original PDF content
        InputStream pdfContent = storagePort.retrieve(originalArtifact.storageReference());

        // 10. Perform selective permanent redaction. Target pages are burn-flattened;
        //     safe untouched pages may retain native PDF content.
        RedactionOutput redactionOutput;
        try {
            redactionOutput = searchable
                    ? pdfRedactionPort.redact(pdfContent, targets, new PdfRedactionPort.RedactionOptions(true, false))
                    : pdfRedactionPort.redact(pdfContent, targets);
        } finally {
            closeQuietly(pdfContent);
        }

        // 11. Verify the generated artifact before it can be stored/exported. The expected
        //     page count comes from source extraction (Document.pages), not from the redaction
        //     adapter's own result, so a page-dropping redaction defect cannot self-validate.
        int expectedSourcePageCount = document.pageCount();

        // Task 0023: the checks run inside the try so the redacted temp output is released on
        // every path (it was left on disk when a check failed), and each check keeps its code.
        try (var redactedContent = redactionOutput.redactedPdfContent()) {
            if (expectedSourcePageCount < 1) {
                throw redactionSafetyFailure(TechnicalFailureCode.REDACTION_SOURCE_PAGES_UNKNOWN,
                        "Source page count is unavailable for redaction verification");
            }
            if (redactionOutput.pagesRendered() != expectedSourcePageCount) {
                throw redactionSafetyFailure(TechnicalFailureCode.REDACTION_PAGE_COUNT_MISMATCH,
                        "Redaction output page count does not match source");
            }
            if (redactionOutput.redactionsApplied() != targets.size()) {
                throw redactionSafetyFailure(TechnicalFailureCode.REDACTION_TARGETS_NOT_APPLIED,
                        "Redaction engine did not apply every expected target");
            }

            long redactedSize = redactedContent.contentLength();
            RedactionVerificationPort.VerificationResult verification;
            InputStream verificationStream = redactedContent.openStream();
            try {
                verification = searchable || !redactedValues.isEmpty()
                        ? redactionVerificationPort.verify(verificationStream, expectedSourcePageCount, targets,
                                searchable, redactedValues)
                        : redactionVerificationPort.verify(verificationStream, expectedSourcePageCount, targets);
            } finally {
                closeQuietly(verificationStream);
            }
            if (!verification.safe()) {
                // Task 0023 C3 (#142): keep the exact failed check as a code (was one generic UNKNOWN).
                TechnicalFailureCode code = verification.failureCode() == null
                        ? TechnicalFailureCode.REDACTION_OUTPUT_UNPARSABLE : verification.failureCode();
                // Task 0165: for a value found in the output, which covered value, how and where (codes only).
                log.warn("DOCUMENT_REDACTION_VERIFICATION_FAILED document={} package={} reasonCode={} pages={} expectedRedactions={} coveredRedactions={} found={}",
                        command.documentId(), command.packageId(), code, verification.pageCount(),
                        verification.expectedRedactionCount(), verification.coveredRedactionCount(),
                        verification.found() == null ? "-" : verification.found());
                throw redactionSafetyFailure(code, "Redacted output failed security verification"
                        + (verification.found() == null ? "" : ": " + verification.found()));
            }
            auditService.recordSuccess(
                    command.tenantId(), SYSTEM_ACTOR,
                    AuditAction.DOCUMENT_REDACTION_VERIFIED, "Document", command.documentId().toString(), command.packageId(),
                    correlationId,
                    "Redaction verified: pages=" + verification.pageCount()
                            + ", expectedRedactions=" + verification.expectedRedactionCount()
                            + ", coveredRedactions=" + verification.coveredRedactionCount()
                            + (searchable
                                    ? ", redactedPagesText=OCR_LAYER, valuesChecked=" + redactedValues.size()
                                    : ", redactedPagesExtractableText=false"
                                            + (redactedValues.isEmpty() ? "" : ", valuesChecked=" + redactedValues.size())));

            // Task 0099: never kept, and so never delivered, with a locked or enabled value still readable in it.
            // Task 0119: the pages a person finished in this case are not read again, and one vision reading per page
            // serves both checks.
            java.util.Set<Integer> donePages = new java.util.TreeSet<>(
                    finishedByAPerson(command.tenantId(), command.packageId(), allFindings));
            // Task 0316 (LV-077): and the pages read clean before review, unchanged and with no box (switch on).
            // Owner guardrail 14 Dec 15:52: not while every page is read again after review.
            if (!finalCheckEveryPage) donePages.addAll(unchangedCleanPages(command, targets, redactedContent::openStream));
            java.util.Map<Integer, com.securedoc.platform.domain.vision.VisionPageResult> readings =
                    new java.util.concurrent.ConcurrentHashMap<>();
            if (finalCheckAsksForAPerson(command, originalArtifact, allFindings, targets, redactedContent::openStream,
                    donePages, readings)
                    || secondCheckAsksForAPerson(command, originalArtifact, allFindings, targets,
                            redactedContent::openStream, donePages, readings)) {
                // Nothing is stored: the document stays REDACTING and the pages go to Review.
                return RedactDocumentResult.of(command.documentId(), null, document.status(), 0);
            }

            if (redactionOutput.signatureRemoved()) {
                // Task 0050: no signer name. The case is the record's resource, so the case panel can ask for it.
                auditService.recordSuccess(command.tenantId(), SYSTEM_ACTOR, AuditAction.DOCUMENT_SIGNATURE_REMOVED,
                        "DocumentPackage", command.packageId().toString(), command.packageId(), correlationId,
                        "Original was digitally signed; the signature no longer applies to the redacted copy: document="
                                + command.documentId());
            }

            // Task 0343a: every check has passed on the copy without the mark; the delivered copy carries it.
            com.securedoc.platform.application.port.out.ReplayableContent delivered = marked
                    ? stampTestMark(command, redactedContent, targets) : redactedContent;
            try {
                if (delivered != redactedContent) redactedSize = delivered.contentLength();
                Checksum redactedChecksum;
                InputStream checksumStream = delivered.openStream();
                try {
                    redactedChecksum = checksumPort.compute(checksumStream);
                } finally {
                    closeQuietly(checksumStream);
                }

                Artifact redactedArtifact = Artifact.create(
                        command.tenantId(),
                        document.id(),
                        ArtifactType.REDACTED,
                        MimeType.of(REDACTED_MIME_TYPE),
                        redactedSize,
                        redactedChecksum
                );

                String storagePath = buildStoragePath(
                        command.tenantId().toString(),
                        command.packageId().toString(),
                        document.id().toString(),
                        ArtifactType.REDACTED.name(),
                        redactedArtifact.id().toString()
                );

                ArtifactStorageReference storageRef;
                InputStream storageStream = delivered.openStream();
                try {
                    storageRef = storagePort.storeForPackage(
                            command.tenantId(), command.packageId(), storagePath, storageStream, redactedSize, REDACTED_MIME_TYPE);
                } finally {
                    closeQuietly(storageStream);
                }

                redactedArtifact.markAvailable(storageRef);
                document.completeProcessing();

                // Task 0057: the meter point, once per document; before the document is saved as processed, so a stop in
                // between can only leave it counted and processed again, never processed and not counted.
                usageMeter.documentProcessed(command.tenantId(), command.packageId(), command.documentId(),
                        expectedSourcePageCount);

                for (Finding finding : confirmedFindings) {
                    finding.markRedacted(SYSTEM_ACTOR);
                }
                if (!confirmedFindings.isEmpty()) {
                    findingRepository.saveAll(confirmedFindings);
                }

                documentRepository.save(document);
                artifactRepository.save(redactedArtifact);
                discardReleases(command);

                RedactionCompletedEvent event = RedactionCompletedEvent.of(
                        command.documentId(), command.packageId(), command.tenantId(),
                        redactedArtifact.id(), redactionOutput.redactionsApplied(), correlationId);
                eventPublisher.publish(event);

                auditService.recordSuccess(
                        command.tenantId(),
                        SYSTEM_ACTOR,
                        AuditAction.DOCUMENT_REDACTION_COMPLETED,
                        "Document",
                        command.documentId().toString(), command.packageId(),
                        correlationId,
                        "Redaction completed: redactions=" + redactionOutput.redactionsApplied()
                                + ", pages=" + redactionOutput.pagesRendered()
                                + ", artifactSize=" + redactedSize
                                + (keptLastFour == 0 ? "" : ", keptLastFour=" + keptLastFour)
                );

                long rasterizedTargetPages = targets.stream()
                        .map(RedactionTarget::pageNumber)
                        .distinct()
                        .count();
                log.info("DOCUMENT_REDACTION_COMPLETED document={} package={} targets={} verifiedTargets={} pages={} targetPagesRasterized={} redactedPagesExtractableText=false status={} durationMs={}",
                        command.documentId(), command.packageId(), targets.size(), verification.coveredRedactionCount(),
                        verification.pageCount(), rasterizedTargetPages, document.status(), elapsedMillis(startedNanos));

                return RedactDocumentResult.of(
                        command.documentId(), redactedArtifact.id(),
                        document.status(), redactionOutput.redactionsApplied());
            } finally {
                if (delivered != redactedContent) delivered.close();
            }
        }
    }

    /**
     * Task 0343a: the finished copy with the test mark stamped (licence for tests only), checked to have gained only the
     * mark: anything else, or no stamp at all, stops the document (LV-RED-006) and nothing is stored or delivered.
     */
    private com.securedoc.platform.application.port.out.ReplayableContent stampTestMark(
            RedactDocumentCommand command, com.securedoc.platform.application.port.out.ReplayableContent finished,
            List<RedactionTarget> targets) {
        if (testMark == null) {
            throw redactionSafetyFailure(TechnicalFailureCode.REDACTION_TEST_MARK_NOT_VERIFIED,
                    "The test mark is not set up, so the copy can't be marked");
        }
        com.securedoc.platform.application.port.out.ReplayableContent stamped;
        try {
            stamped = testMark.stamp(finished, targets);
        } catch (RuntimeException failure) {
            if (Thread.currentThread().isInterrupted()) throw failure;
            log.warn("TEST_MARK_NOT_VERIFIED document={} package={} page=0 why=NOT_STAMPED type={}", command.documentId(),
                    command.packageId(), failure.getClass().getSimpleName());
            throw redactionSafetyFailure(TechnicalFailureCode.REDACTION_TEST_MARK_NOT_VERIFIED,
                    "The test mark could not be stamped");
        }
        com.securedoc.platform.application.port.out.TestMarkPort.Check check;
        try {
            check = testMark.onlyTheMark(finished, stamped);
        } catch (RuntimeException failure) {
            check = com.securedoc.platform.application.port.out.TestMarkPort.Check.failed(0, "NOT_CHECKED");
        }
        if (check == null || !check.onlyTheMark()) {
            stamped.close();
            log.warn("TEST_MARK_NOT_VERIFIED document={} package={} page={} why={}", command.documentId(),
                    command.packageId(), check == null ? 0 : check.page(), check == null ? "NOT_CHECKED" : check.why());
            throw redactionSafetyFailure(TechnicalFailureCode.REDACTION_TEST_MARK_NOT_VERIFIED,
                    "The test mark changed more than the mark itself");
        }
        log.info("TEST_MARK_STAMPED document={} package={}", command.documentId(), command.packageId());
        return stamped;
    }

    /**
     * Task 0099: the finished file is searched with the pattern rules again; a locked or enabled value still found sends
     * its page to a person. Always, for every entity. True when there is one. Task 0119: a value still found on a page
     * a person finished is our defect. Task 0131 (owner): it is logged as one and the page goes back to a person; the
     * document no longer fails (was LV-RED-002).
     */
    /** A page check: its page and checker. A held value (task 0165): also its kind and box. */
    private static String heldKey(Finding f) {
        String key = f.location().pageNumber() + ":" + f.detectorSource().detectorName();
        if (f.entityType() == com.securedoc.platform.domain.finding.EntityType.UNREAD_PAGE
                || !f.location().hasBoundingBox()) return key;
        FindingLocation.BoundingBox b = f.location().boundingBox();
        return key + ":" + f.entityType() + ":" + b.left() + "," + b.top() + "," + b.width() + "," + b.height();
    }

    private boolean finalCheckAsksForAPerson(RedactDocumentCommand command, Artifact original, List<Finding> findings,
                                             List<RedactionTarget> targets,
                                             com.securedoc.platform.application.secondcheck.SecondCheck.Finished finished,
                                             java.util.Set<Integer> finishedByAPerson,
                                             java.util.Map<Integer, com.securedoc.platform.domain.vision.VisionPageResult> readings) {
        if (finalCheck == null) return false;
        TenantRedactionPolicy policy = policyRepository == null ? null
                : policyRepository.findByTenantId(command.tenantId()).orElse(null);
        if (policy == null) policy = TenantRedactionPolicy.defaults(command.tenantId());
        List<Finding> dismissed = findings.stream().filter(f -> f.status() == FindingStatus.DISMISSED).toList();
        List<String> keptByAPerson = readFoundValues(original, dismissed.stream()
                .filter(f -> f.location().endOffset() > f.location().startOffset()).toList())
                .values().stream().map(FoundValue::raw).toList();
        final TenantRedactionPolicy finalPolicy = policy;
        // Check 1 cause 2 (switch final-cover-spends): the check knows the covers by kind (confirmed findings).
        var result = com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.withCovers(
                coversForFinalCheck(findings.stream().filter(f -> f.status() == FindingStatus.CONFIRMED).toList()),
                () -> finalCheck.run(command.tenantId(), command.documentId(), finalPolicy, finished, targets, dismissed,
                keptByAPerson, finishedByAPerson, List.of(),
                com.securedoc.platform.application.secondcheck.FinalPatternCheck.Moment.BEFORE_KEEPING, readings,
                () -> ssnDigits(original, findings), pages -> originalPages(original, pages),
                    () -> releasedValues(command.tenantId(), command.documentId(), original)));
        auditService.recordSuccess(command.tenantId(), SYSTEM_ACTOR, AuditAction.DOCUMENT_FINAL_CHECK, "Document",
                command.documentId().toString(), command.packageId(), command.correlationId(), result.auditDetail());
        if (!result.leftOnCheckedPages().isEmpty()) {
            log.error("DOCUMENT_FINAL_CHECK_LEFT_ON_CHECKED_PAGES document={} package={} pages={}",
                    command.documentId(), command.packageId(), result.leftOnCheckedPages().size());
        }
        if (result.pagesToCheck().isEmpty()) return false;
        log.warn("DOCUMENT_FINAL_CHECK_HELD document={} package={} pagesToCheck={}", command.documentId(),
                command.packageId(), result.pagesToCheck().size());
        pageChecks(result.pagesToCheck());
        findingRepository.saveAll(result.pagesToCheck());
        return true;
    }

    /**
     * Task 0083: where the entity asks for it, a second AI reads the finished file. What it finds is never redacted by
     * itself: each page becomes a page to check by a person, with its kinds only. True when there is one.
     */
    private boolean secondCheckAsksForAPerson(RedactDocumentCommand command, Artifact original, List<Finding> findings,
                                              List<RedactionTarget> targets,
                                              com.securedoc.platform.application.secondcheck.SecondCheck.Finished finished,
                                              java.util.Set<Integer> finishedByAPerson,
                                              java.util.Map<Integer, com.securedoc.platform.domain.vision.VisionPageResult> readings) {
        TenantRedactionPolicy policy = policyRepository == null ? null
                : policyRepository.findByTenantId(command.tenantId()).orElse(null);
        if (policy == null || !policy.secondCheck()) return false;
        // Switched on but not wired: never passed as checked.
        if (secondCheck == null) throw new IllegalStateException("The second check is not available");
        List<Finding> dismissed = findings.stream().filter(f -> f.status() == FindingStatus.DISMISSED).toList();
        List<String> keptByAPerson = readFoundValues(original, dismissed.stream()
                .filter(f -> f.location().endOffset() > f.location().startOffset()).toList())
                .values().stream().map(FoundValue::raw).toList();
        var result = secondCheck.run(command.tenantId(), command.documentId(), policy, finished, targets, dismissed,
                keptByAPerson, finishedByAPerson, readings);
        auditService.recordSuccess(command.tenantId(), SYSTEM_ACTOR, AuditAction.DOCUMENT_SECOND_CHECK, "Document",
                command.documentId().toString(), command.packageId(), command.correlationId(), result.auditDetail());
        if (result.pagesToCheck().isEmpty()) return false;
        pageChecks(result.pagesToCheck());
        findingRepository.saveAll(result.pagesToCheck());
        return true;
    }

    /**
     * Task 0044: the values the confirmed findings cover, read again from the original with the same text extraction
     * the detection used (findings keep only offsets, never a value: task 0015); task 0228: and the same reading. Held in memory for the final check
     * and dropped with this call; never saved or logged. None without the extraction port or without findings.
     * Task 0047: only the pages with findings are read again (the values are only there); the final check still
     * compares every output page's text with them.
     */
    /**
     * C's look 10:44 on the final check's business numbers: the digits of every SSN and ITIN finding of the document
     * (any status), read from the original. Null when one of them has no text value to read (a box only): then the
     * final check lets no business number go (fail closed).
     */
    private java.util.Set<String> ssnDigits(Artifact original, List<Finding> findings) {
        return ssnDigitsOf(original, findings);
    }

    /**
     * W10 (ssn-named-kind-quote; design chat 16:41): the values detection let go as business numbers, each with the
     * digits read from the original's page at its box (with the reading Find used). The file keeps no value or digits.
     * A release whose box holds other than 9 digits is left out (its value is held as before). Asked only by the final
     * check, only with its switch on and an SSN-shaped hit; a failure is the check's to treat as "none" (fail closed).
     */
    /**
     * C's look 17:03 on ssn-release-final-check: once the document is kept, its RELEASED_VALUES file has no reader left
     * (the final check that honours it has run), so it goes. It holds no value; a failure here is logged and never
     * stops the kept document (the file then goes with the next detection or the erasure, as before).
     */
    private void discardReleases(RedactDocumentCommand command) {
        try {
            new com.securedoc.platform.application.pipeline.PageBatchFiles(artifactRepository, storagePort, checksumPort)
                    .discard(ArtifactType.RELEASED_VALUES, command.documentId(), command.tenantId());
        } catch (RuntimeException e) {
            log.warn("RELEASED_VALUES_NOT_DISCARDED document={} reason={}", command.documentId(),
                    e.getClass().getSimpleName());
        }
    }

    private List<com.securedoc.platform.application.secondcheck.FinalPatternCheck.Released> releasedValues(
            com.securedoc.platform.domain.identity.TenantId tenantId,
            com.securedoc.platform.domain.identity.DocumentId documentId, Artifact original) {
        List<com.securedoc.platform.application.detection.service.ReleasedValues.Release> releases = new ArrayList<>();
        new com.securedoc.platform.application.pipeline.PageBatchFiles(artifactRepository, storagePort, checksumPort)
                .loadAll(com.securedoc.platform.domain.artifact.ArtifactType.RELEASED_VALUES, documentId, tenantId,
                        com.securedoc.platform.application.detection.service.ReleasedValues::read)
                .forEach(releases::addAll);
        if (releases.isEmpty()) return List.of();
        java.util.Set<Integer> pages = new java.util.TreeSet<>();
        releases.forEach(r -> pages.add(r.page()));
        java.util.Map<Integer, TextExtractionPort.PageText> originals = originalPages(original, pages);
        List<com.securedoc.platform.application.secondcheck.FinalPatternCheck.Released> out = new ArrayList<>();
        for (var r : releases) {
            TextExtractionPort.PageText page = originals.get(r.page());
            if (page == null) continue;
            String digits = digitsAt(page, r.box());
            if (digits.length() != 9) continue;
            out.add(new com.securedoc.platform.application.secondcheck.FinalPatternCheck.Released(r.page(), r.kind(),
                    r.box(), digits));
        }
        log.info("FINAL_CHECK_RELEASES document={} kept={} readable={}", documentId, releases.size(), out.size());
        return out;
    }

    /** The digits of the page's characters whose boxes lie at least half inside {@code box}, in reading order. */
    static String digitsAt(TextExtractionPort.PageText page,
                           com.securedoc.platform.domain.finding.FindingLocation.BoundingBox box) {
        StringBuilder digits = new StringBuilder();
        if (page.spans() == null) return "";
        for (TextExtractionPort.TextSpan span : page.spans()) {
            if (span.endOffset() > page.text().length() || span.endOffset() <= span.startOffset()) continue;
            double w = Math.min(span.left() + span.width(), box.left() + box.width()) - Math.max(span.left(), box.left());
            double h = Math.min(span.top() + span.height(), box.top() + box.height()) - Math.max(span.top(), box.top());
            double area = span.width() * span.height();
            if (w <= 0 || h <= 0 || area <= 0 || w * h < 0.5 * area) continue;
            page.text().substring(span.startOffset(), span.endOffset()).chars().filter(Character::isDigit)
                    .forEach(c -> digits.append((char) c));
        }
        return digits.toString();
    }

    private java.util.Set<String> ssnDigitsOf(Artifact original, List<Finding> findings) {
        List<Finding> ssns = findings.stream().filter(f -> f.entityType() == com.securedoc.platform.domain.finding.EntityType.SSN
                || f.entityType() == com.securedoc.platform.domain.finding.EntityType.ITIN).toList();
        if (ssns.isEmpty()) return java.util.Set.of();
        java.util.Map<Finding, FoundValue> values = readFoundValues(original, ssns);
        if (values.size() != ssns.size()) return null;
        java.util.Set<String> digits = new java.util.HashSet<>();
        for (FoundValue value : values.values()) {
            String d = value.raw().replaceAll("\\D", "");
            if (!d.isEmpty()) digits.add(d);
        }
        return digits;
    }

    /**
     * W10 cause 4: the original's pages asked for, with the reading Find used (as {@link #readFoundValues}), for the final
     * check's page before. Read only when the check asks (its switch on and a hit on the next page).
     */
    private java.util.Map<Integer, TextExtractionPort.PageText> originalPages(Artifact originalArtifact,
                                                                            java.util.Set<Integer> pageNumbers) {
        if (textExtractionPort == null || pageNumbers == null || pageNumbers.isEmpty()) return java.util.Map.of();
        return originalPagesAsFound(originalArtifact, pageNumbers);
    }

    private java.util.Map<Finding, FoundValue> readFoundValues(Artifact originalArtifact, List<Finding> confirmedFindings) {
        return readFoundValues(originalArtifact, confirmedFindings, null);
    }

    /** Task 0390: {@code kindsOn}, the policy's kinds (null: unknown, a zone's number always counts as covered). */
    private java.util.Map<Finding, FoundValue> readFoundValues(Artifact originalArtifact, List<Finding> confirmedFindings,
                                                               java.util.Set<com.securedoc.platform.domain.finding.EntityType> kindsOn) {
        if (textExtractionPort == null || confirmedFindings.isEmpty()) return java.util.Map.of();
        java.util.Set<Integer> pagesWithFindings = new java.util.TreeSet<>();
        // Task 0151: a box a person drew (or any finding without a text span) has no value to compare, so its page is
        // not read again: a document that stopped while its text was read is redacted from its boxes alone.
        for (Finding finding : confirmedFindings) {
            if (finding.location().endOffset() > finding.location().startOffset()) {
                pagesWithFindings.add(finding.location().pageNumber());
            }
        }
        if (pagesWithFindings.isEmpty()) return java.util.Map.of();
        // Task 0064: a page only the vision model (or a person) could read has no text value to compare.
        // Task 0228: with the reading Find used (its offsets are into that reading's text), never the step's own.
        java.util.Map<Integer, TextExtractionPort.PageText> pages = originalPagesAsFound(originalArtifact,
                pagesWithFindings);
        java.util.Map<Finding, FoundValue> values = new java.util.IdentityHashMap<>();
        java.util.Map<Integer, List<com.securedoc.platform.application.detection.ownlabel.MrzZone.Zone>> zones =
                new java.util.HashMap<>();
        for (Finding finding : confirmedFindings) {
            FindingLocation location = finding.location();
            TextExtractionPort.PageText page = pages.get(location.pageNumber());
            if (page == null) continue;
            String text = page.text();
            int start = location.startOffset();
            int end = location.endOffset();
            if (start >= 0 && end > start && end <= text.length()) {
                values.put(finding, new FoundValue(text.substring(start, end),
                        page.source() == TextExtractionPort.ExtractionSource.NATIVE_PDF_TEXT,
                        zoneLines(text, start, end, zones.computeIfAbsent(location.pageNumber(), n -> mrzCheck
                                ? com.securedoc.platform.application.detection.ownlabel.MrzZone.find(text, mrzOcrTolerant)
                                : List.of()), zoneRowGuard ? onPage(confirmedFindings, location.pageNumber()) : null, kindsOn)));
            }
        }
        return values;
    }

    /** Task 0323: the known lines of the confirmed zone whose lines hold [start, end); empty: none. */
    static List<String> zoneLines(String text, int start, int end,
                                  List<com.securedoc.platform.application.detection.ownlabel.MrzZone.Zone> zones,
                                  List<int[]> coveredOnPage,
                                  java.util.Set<com.securedoc.platform.domain.finding.EntityType> kindsOn) {
        for (var zone : zones) {
            for (int n = 0; n < zone.lineStarts().length; n++) {
                if (start >= zone.lineStarts()[n] && end <= zone.lineEnds()[n]) {
                    return com.securedoc.platform.application.detection.ownlabel.MrzZone.knownLines(text, zone,
                            numberCovered(zone, coveredOnPage, kindsOn));
                }
            }
        }
        return List.of();
    }

    /**
     * Task 0390 (C's review 22:53, design chat 22:57): the zone's number counts as covered unless the guard is on
     * ({@code coveredOnPage} given), the policy's kinds are known and the number's own kind is off, and no confirmed
     * finding reaches it. With the kind on it always counts as covered, whether or not detection found it as text (a
     * box-only finding, another reading, a miss): a readable number is then never explained away as the zone's own.
     */
    static boolean numberCovered(com.securedoc.platform.application.detection.ownlabel.MrzZone.Zone zone,
                                 List<int[]> coveredOnPage,
                                 java.util.Set<com.securedoc.platform.domain.finding.EntityType> kindsOn) {
        return coveredOnPage == null || kindsOn == null || kindsOn.contains(zone.number().kind())
                || reaches(coveredOnPage, zone.number());
    }

    /** Task 0390: the offsets [start, end) of the confirmed findings on {@code page}. */
    private static List<int[]> onPage(List<Finding> findings, int page) {
        List<int[]> ranges = new ArrayList<>();
        for (Finding f : findings) {
            FindingLocation l = f.location();
            if (l.pageNumber() == page && l.startOffset() >= 0 && l.endOffset() > l.startOffset()) {
                ranges.add(new int[] {l.startOffset(), l.endOffset()});
            }
        }
        return ranges;
    }

    /** Task 0390: a range overlaps the field. */
    private static boolean reaches(List<int[]> ranges,
                                   com.securedoc.platform.application.detection.ownlabel.MrzZone.Field field) {
        for (int[] r : ranges) if (r[0] < field.end() && field.start() < r[1]) return true;
        return false;
    }

    /** A value read again from the original, in memory for this redaction only; never printed. */
    private record FoundValue(String raw, boolean exact, List<String> zoneLines) {
        @Override
        public String toString() {
            return "FoundValue[exact=" + exact + "]";
        }
    }

    /** At least this many letters and digits, so at least as many stay covered as are shown. */
    private static final int KEEP_LAST_FOUR_MINIMUM = 8;
    /** Numbers of exactly nine digits. */
    private static final java.util.Set<com.securedoc.platform.domain.finding.EntityType> NINE_DIGITS = java.util.Set.of(
            com.securedoc.platform.domain.finding.EntityType.SSN, com.securedoc.platform.domain.finding.EntityType.ITIN,
            com.securedoc.platform.domain.finding.EntityType.EIN,
            com.securedoc.platform.domain.finding.EntityType.BANK_ROUTING_NUMBER);

    /**
     * Task 0062, style "keep the last 4". The digits are taken from the original here, at redaction time. Anything not
     * certain is removed in full: a locked item; text read by OCR (a misread digit would be drawn as fact); a value
     * that is too short, goes over a line, or doesn't end in four digits; a box that touches another redaction or is
     * not a single line of text; and four digits that are themselves a redacted value elsewhere in the document.
     */
    private static List<RedactionTarget> keepLastFour(List<Finding> findings, List<RedactionTarget> targets,
                                                      java.util.Map<Finding, FoundValue> values) {
        if (findings.size() != targets.size()) return targets;
        RedactedValues removed = RedactedValues.of(findings.stream()
                .filter(f -> !wantsLastFour(f) && values.containsKey(f)).map(f -> values.get(f).raw()).toList());
        List<RedactionTarget> out = new ArrayList<>(targets.size());
        for (int n = 0; n < findings.size(); n++) {
            RedactionTarget target = targets.get(n);
            FoundValue value = values.get(findings.get(n));
            boolean alone = targets.stream().noneMatch(t -> t != target && t.intersects(target));
            if (wantsLastFour(findings.get(n)) && value != null && value.exact() && alone
                    && target.width() > target.height()) {
                String raw = value.raw().strip();
                String compared = RedactedValues.comparable(raw);
                if (raw.indexOf('\n') < 0 && raw.indexOf('\r') < 0
                        && compared.length() >= KEEP_LAST_FOUR_MINIMUM && raw.matches("(?s).*[0-9]{4}")
                        // A span that holds only part of such a number would show digits that are not its last four.
                        && (!NINE_DIGITS.contains(findings.get(n).entityType())
                                || raw.chars().filter(c -> c >= '0' && c <= '9').count() == 9)) {
                    String lastFour = raw.substring(raw.length() - 4);
                    if (!removed.appearsIn(lastFour)) {
                        out.add(target.keeping(new PdfRedactionPort.KeptDigits(lastFour,
                                Math.min(0.5, 4.0 / raw.length()))));
                        continue;
                    }
                }
            }
            out.add(target);
        }
        return out;
    }

    /**
     * Task 0225 (c, design chat 5 Dec 12:20): each cover carries the characters of the value it removes, read again from
     * the original for this redaction (in memory only, never saved or logged), so the final check can tell a vision item
     * on that cover re-reporting it from one on another value. A finding without a text span has none.
     */
    private static List<RedactionTarget> withCoveredCharacters(List<Finding> findings, List<RedactionTarget> targets,
                                                               java.util.Map<Finding, FoundValue> values) {
        if (findings.size() != targets.size()) return targets;
        List<RedactionTarget> out = new ArrayList<>(targets.size());
        for (int n = 0; n < findings.size(); n++) {
            FoundValue value = values.get(findings.get(n));
            out.add(value == null ? targets.get(n)
                    : targets.get(n).covering(new PdfRedactionPort.CoveredCharacters(value.raw(),
                            findings.get(n).entityType(), value.zoneLines())));
        }
        return out;
    }

    private static boolean wantsLastFour(Finding finding) {
        return finding.redactionStyle() == com.securedoc.platform.domain.business.RedactionStyle.KEEP_LAST_FOUR
                && com.securedoc.platform.domain.business.RedactionCatalog.lastFourAllowed().contains(finding.entityType());
    }

    /**
     * Design chat 14 Dec 11:48 (B's 11:46): in the development debug trace only, each page's cover list, so a wrong cover
     * of a round can be traced to the step that made it: kind, box, kept digits, and the step (a finding and its
     * detector, a turned-line copy, a same-page copy). No value is written. Nothing when page tracing is off.
     */
    static void traceTargets(String moment, List<Finding> findings, List<RedactionTarget> fromFindings,
                             List<RedactionTarget> withTurned, List<RedactionTarget> targets) {
        if (!com.securedoc.platform.application.debug.DebugTrace.on()) return;
        List<Finding> boxed = findings.stream().filter(f -> f.location().hasBoundingBox()).toList();
        java.util.Map<RedactionTarget, Integer> own = new java.util.IdentityHashMap<>();
        for (int n = 0; n < fromFindings.size(); n++) own.put(fromFindings.get(n), n);
        java.util.Set<RedactionTarget> turned = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        turned.addAll(withTurned);
        for (RedactionTarget t : targets) {
            String kind = "";
            String step;
            Integer i = own.get(t);
            if (i != null) {
                Finding f = fromFindings.size() == boxed.size() ? boxed.get(i) : null;
                kind = f == null ? "" : f.entityType().name();
                step = f == null ? "finding" : "finding:" + f.detectorSource().detectorName();
            } else if (turned.contains(t)) {
                step = "turnedLineCopy";
            } else {
                step = "samePageCopy";
            }
            com.securedoc.platform.application.debug.DebugTrace.record(t.pageNumber(), "redaction.targets",
                    com.securedoc.platform.application.debug.DebugTrace.data("moment", moment, "kind", kind, "step", step,
                            "box", String.format(java.util.Locale.ROOT, "[%.4f,%.4f,%.4f,%.4f]", t.left(), t.top(),
                                    t.width(), t.height()),
                            "keptDigits", t.kept() == null ? 0 : 4, "turned", t.isTurned()));
        }
    }

    /**
     * Check 1, work10c cause 2 (C's look (b), 15 Dec 05:10): the covers the final check may count as spending a label
     * beside them: the covered findings with a place, minus every one the final check or the second check added (a wrong
     * cover of theirs must never free the true value under it). The rule acts only with the switch on.
     */
    static List<com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.Cover> coversForFinalCheck(
            List<Finding> covered) {
        List<com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.Cover> covers = new ArrayList<>();
        for (Finding f : covered) {
            if (!f.location().hasBoundingBox()) continue;
            String detector = f.detectorSource() == null ? null : f.detectorSource().detectorName();
            if (com.securedoc.platform.application.secondcheck.FinalPatternCheck.SOURCE.equals(detector)
                    || com.securedoc.platform.application.secondcheck.SecondCheck.SOURCE.equals(detector)) continue;
            FindingLocation.BoundingBox b = f.location().boundingBox();
            covers.add(new com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.Cover(
                    f.location().pageNumber(), f.entityType(), b.left(), b.top(), b.width(), b.height()));
        }
        return covers;
    }

    private List<RedactionTarget> buildRedactionTargets(List<Finding> findings) {
        List<RedactionTarget> targets = new ArrayList<>();

        for (Finding finding : findings) {
            FindingLocation location = finding.location();
            if (location.hasBoundingBox()) {
                FindingLocation.BoundingBox box = location.boundingBox();
                targets.add(RedactionTarget.of(
                        location.pageNumber(),
                        box.left(), box.top(), box.width(), box.height()));
            }
            // A confirmed finding without a bounding box never reaches here: step 6 fails the document closed
            // when ANY confirmed finding lacks a trusted location. Zero targets is allowed.
        }

        return targets;
    }

    private void handleFailure(RedactDocumentCommand command, CorrelationId correlationId, Exception e) {
        // Task 0023 C3: the audit carries the classified code ("Redaction failed: dependency=…,
        // code=…, retryable=…, attempts=…"), which the case panel parses; the event keeps a fixed
        // sentence. Neither carries exception text.
        String eventReason = TechnicalFailureClassifier.classify(e).failureCode()
                == TechnicalFailureCode.REDACTION_LOCATION_MISSING
                ? FailureReasonSanitizer.sanitize("Redaction location could not be determined")
                : FailureReasonSanitizer.redactionFailed();
        failDocument(command, correlationId, eventReason,
                TechnicalFailureClassifier.safeAuditDetail(e, FailureReasonSanitizer.redactionFailed()));
    }

    /** Task 0023 C3: a fail-closed redaction safety stop with its exact code. Never retried. */
    private static TechnicalDependencyException redactionSafetyFailure(TechnicalFailureCode code, String safeMessage) {
        return new TechnicalDependencyException(TechnicalDependency.REDACTION, code, false, safeMessage);
    }

    /**
     * Marks the document as FAILED, publishes failure event, and audits.
     * Used both for safety fail-closed (no bounding boxes) and real errors.
     */
    private void failDocument(RedactDocumentCommand command, CorrelationId correlationId, String reason,
                              String auditDetail) {
        // Mark document failed
        try {
            documentRepository.findByIdAndTenantId(command.documentId(), command.tenantId())
                    .ifPresent(doc -> {
                        doc.fail();
                        documentRepository.save(doc);
                    });
        } catch (Exception stepFailure) {
            // Best-effort. Task 0023: no longer silent; type only, never the message.
            logFailStep(command, "MARK_FAILED", stepFailure);
        }

        // Publish failure event
        try {
            RedactionFailedEvent event = RedactionFailedEvent.of(
                    command.documentId(), command.packageId(), command.tenantId(),
                    reason, correlationId);
            eventPublisher.publish(event);
        } catch (Exception stepFailure) {
            logFailStep(command, "PUBLISH_EVENT", stepFailure);
        }

        // Audit
        try {
            auditService.recordFailure(
                    command.tenantId(),
                    SYSTEM_ACTOR,
                    AuditAction.DOCUMENT_PROCESSING_FAILED,
                    "Document",
                    command.documentId().toString(), command.packageId(),
                    correlationId,
                    auditDetail
            );
        } catch (Exception stepFailure) {
            logFailStep(command, "AUDIT", stepFailure);
        }
    }

    private static void logFailStep(RedactDocumentCommand command, String step, Exception failure) {
        log.warn("DOCUMENT_REDACTION_FAIL_STEP_FAILED document={} package={} step={} failureType={}",
                command.documentId(), command.packageId(), step, failure.getClass().getSimpleName());
    }

    private long elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000L;
    }

    private String buildStoragePath(String tenantId, String packageId, String documentId,
                                     String artifactType, String artifactId) {
        return tenantId + "/" + packageId + "/" + documentId + "/" + artifactType + "/" + artifactId;
    }

    private void closeQuietly(InputStream stream) {
        if (stream != null) {
            try { stream.close(); } catch (Exception ignored) {}
        }
    }

    /**
     * Task 0105: a page check is never without a reader; the reason is the check that held the page. Task 0318: with
     * the evidence record switched on, each one also carries its record (its reader, its own label, whether an AI found
     * it) before it is saved.
     */
    private void pageChecks(List<com.securedoc.platform.domain.finding.Finding> pages) {
        for (var page : pages) {
            placeForPerson(page);
            if (evidenceRecord && page.evidence() == null) {
                page.applyEvidence(com.securedoc.platform.application.detection.service.EvidenceOf.placed(page));
            }
            // Task 0318 fix: the label slots as the hold's own reason says.
            if (evidenceRecord) page.applyEvidence(com.securedoc.platform.application.detection.service.EvidenceOf.verdict(
                    page.evidence(), page.placement()));
        }
    }

    private static void placeForPerson(com.securedoc.platform.domain.finding.Finding page) {
        if (page.placement() != null) return;
        page.applyPlacement(com.securedoc.platform.domain.finding.FindingPlacement.forPerson(
                com.securedoc.platform.domain.finding.FindingPlacement.Reader.PAGE_CHECK,
                com.securedoc.platform.domain.finding.FindingPlacement.Method.CHECK,
                com.securedoc.platform.domain.finding.FindingPlacement.How.PAGE, page.detectorSource().detectorName()));
    }
}
