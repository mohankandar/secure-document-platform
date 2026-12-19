package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.application.debug.DebugTracePages;
import com.securedoc.platform.application.detection.service.FindingLocationMapper;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.domain.business.RedactionCatalog;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Confidence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Task 0099: the guard before anything is kept for delivery. The finished file is read as a reader of it would read it
 * (each page's text, with OCR where a page is a picture and the text OCR doesn't see) and searched with the pattern
 * rules again. A locked kind, or a kind the entity has on, still found there stops delivery: the page goes to Review
 * with the kinds. Not switchable. What a person decided to keep visible, and digits kept on purpose, are no hit.
 * Values live in memory for this call; none is saved, logged or shown.
 * <p>Task 0165 (E5, D9): the reading is decided by the same own-label rule as detection (0162): a value of a kind the
 * entity has on (or a locked kind) that the rule covers or sends to a person is held as itself, with its box and the
 * reason; one the rule drops raises nothing. Each held value logs which reader of the finished file raised it.
 */
public final class FinalPatternCheck {
    private static final Logger log = LoggerFactory.getLogger(FinalPatternCheck.class);

    /** The detector name of a page the final check sends to a person; its version holds the kinds. */
    public static final String SOURCE = "final-check";
    /** Short names for the kinds: a finding stores them in 50 characters. Never rename one. */
    private static final Map<EntityType, String> CODES = codes();
    private static final double SAME_PLACE = 0.3;
    private static final int MAX_PAGES_NAMED = 20;

    private final TextExtractionPort extraction;
    private final SensitiveDataDetectionPort patterns;

    public FinalPatternCheck(TextExtractionPort extraction, SensitiveDataDetectionPort patterns) {
        this.extraction = Objects.requireNonNull(extraction);
        this.patterns = Objects.requireNonNull(patterns);
    }


    /**
     * Task 0338 (owner 12 Dec 11:25, test runs only): true while the vision model must not read the finished file, to
     * measure the first check alone. Wired from {@code securedoc.test.final-check-vision.enabled=false} and only under a
     * licence for tests; never false in a product's default. Everything else of the check runs as before.
     */
    private java.util.function.BooleanSupplier visionOffForTests = () -> false;

    /** Task 0338: the vision model reads nothing of the finished file while {@code off} says so (tests only). */
    public FinalPatternCheck withVisionOffForTests(java.util.function.BooleanSupplier off) {
        this.visionOffForTests = Objects.requireNonNull(off);
        return this;
    }

    /** Task 0103: null where vision is not wired. */
    private com.securedoc.platform.application.port.out.PageRouteRepository routes;
    private com.securedoc.platform.application.port.out.PageImagePort images;
    private com.securedoc.platform.application.port.out.VisionModelPort vision;

    /**
     * Task 0147 (owner, D14, D15): the case's own field values (normalized, as {@code CaseOwnValues.normalized}); an
     * ID-like hit over one of them, matched loosely, is the case's own number, not a value left behind. Null: not wired.
     */
    private java.util.function.BiFunction<TenantId, DocumentId, Set<String>> ownValues;

    public FinalPatternCheck withOwnCaseValues(java.util.function.BiFunction<TenantId, DocumentId, Set<String>> values) {
        this.ownValues = java.util.Objects.requireNonNull(values);
        return this;
    }

    /**
     * W10 cause 1 (round 20261214-150239): with {@code securedoc.detection.other-label-beats-shape.enabled} on, detection
     * lets an SSN-shaped business reference go ({@code BusinessLabelHolds}), and this check, reading the same rule on
     * the finished page, held it again: as proposed it was covered as an SSN. On: the same values are let go here, by
     * the same test (an own SSN label beside it, or the same digits held elsewhere on the pages read, still hold).
     */
    private boolean businessNumbersLetGo;

    /**
     * C's look 10:44: detection's guard 5 (the same digits are an SSN finding elsewhere) cannot be seen on the finished
     * text, where every covered SSN is gone. So a business-number hit is let go only when its digits are not among the
     * digits of the document's SSN and ITIN findings from detection, of any status, read from the original. The caller
     * gives them per run, read only when needed; none given (null), nothing is let go.
     */
    private static final ThreadLocal<java.util.function.Supplier<Set<String>>> DETECTED_SSN_DIGITS = new ThreadLocal<>();

    /**
     * W10 (ssn-named-kind-quote; C's look 14 Dec 16:15, design chat 16:41): an SSN-shaped value detection let go as a
     * business number (the text AI's proof) is let go here too, but only that value at its own place: the same page,
     * an SSN or ITIN hit whose box overlaps the release's box by at least half of the smaller, and the same digits, which
     * the caller reads from the original's page at the release's box. A true SSN on the same row, or a copy of the same
     * digits elsewhere, is held as before. Releases unknown or unreadable: nothing is let go (fail closed).
     */
    private boolean namedKindRelease;

    /** A release as the final check compares it: its page, kind and box, with the digits read from the original there. */
    public record Released(int page, EntityType kind, BoundingBox box, String digits) {
        public Released {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(box, "box");
            digits = digits == null ? "" : digits;
        }
    }

    private static final ThreadLocal<java.util.function.Supplier<List<Released>>> RELEASED = new ThreadLocal<>();
    private static final double RELEASE_PLACE = 0.5;

    public FinalPatternCheck withNamedKindRelease(boolean on) {
        this.namedKindRelease = on;
        return this;
    }

    /** The releases given for this run, read once; none when the switch is off, none given or unreadable. */
    private static final class Releases {
        private final boolean on;
        private List<Released> read;

        Releases(boolean on) {
            this.on = on;
        }

        List<Released> get() {
            if (!on) return List.of();
            if (read == null) {
                java.util.function.Supplier<List<Released>> given = RELEASED.get();
                try {
                    read = given == null ? List.of() : List.copyOf(given.get());
                } catch (RuntimeException e) {
                    log.warn("FINAL_CHECK_RELEASES_NOT_READ reason={}", e.getClass().getSimpleName());
                    read = List.of();
                }
            }
            return read;
        }
    }

    /** The hit is the released value at its own place: same page, an SSN or ITIN, half the box, the same 9 digits. */
    static boolean isReleased(List<Released> releases, int page, EntityType type, BoundingBox box, String value) {
        if (releases.isEmpty() || box == null || value == null) return false;
        if (type != EntityType.SSN && type != EntityType.ITIN) return false;
        String digits = value.replaceAll("\\D", "");
        if (digits.length() != 9) return false;
        for (Released r : releases) {
            if (r.page() != page || (r.kind() != EntityType.SSN && r.kind() != EntityType.ITIN)) continue;
            if (r.digits().length() != 9 || !r.digits().equals(digits)) continue;
            if (overlap(r.box(), box) >= RELEASE_PLACE) return true;
        }
        return false;
    }

    public FinalPatternCheck withOtherLabelBeatsShape(boolean on) {
        this.businessNumbersLetGo = on;
        return this;
    }

    /**
     * The finished page shows no words under a cover, so a cover that runs over the next row's caption hides that label,
     * and the value below it reads as one with no label. On: the rules read each covered page with the original's words
     * of letters under its covers added back, as labels only ({@link #labelsUnderCovers}).
     */
    private boolean labelsUnderCovers;

    public FinalPatternCheck withLabelsUnderCovers(boolean on) {
        this.labelsUnderCovers = on;
        return this;
    }

    /** The share of a word's box inside a cover for the word to stand under that cover. */
    private static final double UNDER_A_COVER = 0.5;

    /** The caller's reading of the original's pages (numbers asked, text and words); given per run, or none. */
    private static final ThreadLocal<java.util.function.Function<Set<Integer>, Map<Integer, TextExtractionPort.PageText>>>
            ORIGINAL_PAGES = new ThreadLocal<>();


    /**
     * Owner guardrail 14 Dec 15:52 (partial-page hold; design chat 15:59): before the finished file is kept, every
     * picture page is read again, the pages a person finished (task 0119) and a page whose page check a person cleared
     * included ({@code securedoc.redaction.final-check-every-page.enabled}, default on). A person's word stands: what
     * they dismissed or kept, the kinds they let stand on a page check, and, on a page whose page check they cleared,
     * this check's own "could not read" (UNREAD), as task 0225 does for a "not placed" page, so the page never comes back
     * for that alone. Anything else read there goes to a person, and the page is named as left on a checked page.
     * Before review ({@link Moment#BEFORE_REVIEW}) nothing changes.
     */
    private boolean everyPage;

    public FinalPatternCheck withEveryPage(boolean on) {
        this.everyPage = on;
        return this;
    }

    /** The page has a page check (no box) a person cleared: detection's, the second check's or this check's own. */
    private static boolean clearedPageCheck(List<Finding> dismissed, int page) {
        return dismissed.stream().anyMatch(f -> f.entityType() == EntityType.UNREAD_PAGE
                && f.location().pageNumber() == page && !f.location().hasBoundingBox());
    }

    private Set<String> ownValuesOf(TenantId tenantId, DocumentId documentId) {
        if (ownValues == null) return Set.of();
        try {
            Set<String> values = ownValues.apply(tenantId, documentId);
            return values == null ? Set.of() : values;
        } catch (RuntimeException unreadable) {
            return Set.of(); // nothing is dropped
        }
    }

    /**
     * Task 0103 (owner's run 2): the pages that were a picture in the original (read by OCR or by the vision model)
     * are also read by the vision model in the finished file, when the entity's vision switch is on. OCR can misread
     * handwriting, so the pattern search alone can't see what is left there.
     */
    public FinalPatternCheck withVision(com.securedoc.platform.application.port.out.PageRouteRepository pageRoutes,
                                        com.securedoc.platform.application.port.out.PageImagePort pageImages,
                                        com.securedoc.platform.application.port.out.VisionModelPort model) {
        this.routes = Objects.requireNonNull(pageRoutes);
        this.images = Objects.requireNonNull(pageImages);
        this.vision = Objects.requireNonNull(model);
        return this;
    }

    /**
     * Verify: every page of the finished file is decoded, as a barcode is one more reading of the page. A barcode whose
     * text holds a value of an on kind holds its page; one with nothing sensitive in it (a postal code, a link), or
     * whose text is exactly one of the entity's routing markers, stays and is not held. A page that could not be
     * decoded is held where it has an ID kind finding (or where that is not known), as before every page was decoded;
     * elsewhere it is counted ({@link Result#barcodesUnreadable}) to be measured before deciding. Off: not wired.
     */
    private boolean barcodeCheck;
    /** The pages with an ID kind finding; null where that is not known (every page counts as one). */
    private java.util.function.BiFunction<TenantId, DocumentId, Set<Integer>> idPages = (tenant, document) -> null;
    private java.util.function.Function<TenantId, Set<String>> routingMarkers = tenant -> Set.of();

    /** Without the entity's ID pages and routing markers: an undecodable page is always held, no marker is let stay. */
    public FinalPatternCheck withBarcodeCheck() {
        this.barcodeCheck = true;
        return this;
    }

    public FinalPatternCheck withBarcodeCheck(java.util.function.BiFunction<TenantId, DocumentId, Set<Integer>> idPages,
                                              java.util.function.Function<TenantId, Set<String>> routingMarkers) {
        this.barcodeCheck = true;
        this.idPages = Objects.requireNonNull(idPages);
        this.routingMarkers = Objects.requireNonNull(routingMarkers);
        return this;
    }

    /** Why a page is held by the barcode and machine-readable-zone step (codes only, never a value). */
    static final String BARCODE_DECODES = "BARCODE_DECODES";
    static final String BARCODE_NOT_CHECKED = "BARCODE_NOT_CHECKED";
    static final String MRZ_DATE_READABLE = "MRZ_DATE_READABLE";

    private com.securedoc.platform.application.reading.ReadingEngine platformReading =
            com.securedoc.platform.application.reading.ReadingEngine.STANDARD;

    /**
     * Task 0228 (2) (design chat 5 Dec 15:45): the platform's reading. When it is not the standard one, the vision pages
     * of the finished file are read with it too, and a vision item whose characters the standard reading has nowhere
     * is placed on its words. The standard reading stays the check's own: its rules and holds are unchanged.
     */
    public FinalPatternCheck withPlatformReading(com.securedoc.platform.application.reading.ReadingEngine engine) {
        this.platformReading = Objects.requireNonNull(engine);
        return this;
    }

    /**
     * Task 0228 (2), 0232: the pages of the finished file read again, as the platform's other reading reads them; none with the
     * standard reading or when that reading fails (then each item is decided on the standard words alone, as before:
     * never "placed" for it). A page the reading service did not read is read the standard way (its own fallback,
     * logged READING_FALLBACK): the same words again, so nothing more is placed.
     */
    private Map<Integer, TextExtractionPort.PageText> otherReading(SecondCheck.Finished finished, Set<Integer> pages) {
        if (platformReading == com.securedoc.platform.application.reading.ReadingEngine.STANDARD) return Map.of();
        if (pages.isEmpty()) return Map.of();
        try (InputStream in = finished.open()) {
            Map<Integer, TextExtractionPort.PageText> out = new java.util.HashMap<>();
            for (TextExtractionPort.PageText page : com.securedoc.platform.application.reading.ReadingScope.using(
                    platformReading, () -> extraction.extractByOcr(in, "application/pdf", pages)).pages()) {
                out.put(page.pageNumber(), page);
            }
            return out;
        } catch (IOException | RuntimeException notRead) {
            if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("The final check was interrupted");
            log.warn("FINAL_CHECK_OTHER_READING_FAILED reason={}", notRead.getClass().getSimpleName());
            return Map.of();
        }
    }

    /**
     * What the vision model still sees on the finished page; UNREAD when its answer can't be used or it can't be asked.
     * Task 0119: with {@code readings}, a page the second check's vision reading already read is not asked again.
     * Task 0165: with the page's words, each box is decided by the own-label rule as in detection; no value there is
     * no hit.
     */
    private List<SecondCheck.Seen> readFinishedPage(TextExtractionPort.PageText words,
                                                    TextExtractionPort.PageText otherWords, TenantRedactionPolicy policy,
                                                    SecondCheck.Finished finished, List<RedactionTarget> targets,
                                                    List<Finding> dismissed,
                                                    Map<Integer, com.securedoc.platform.domain.vision.VisionPageResult> readings,
                                                    Set<String> own) {
        try {
            return SecondCheck.readItems(images, SecondCheck.sharing(vision, readings), words.pageNumber(), words.text(),
                    words, otherWords, policy, finished, targets, dismissed, new LinkedHashSet<>(), own);
        } catch (RuntimeException notAsked) {
            if (Thread.currentThread().isInterrupted()) throw notAsked;
            // The model could not be asked: the page is not delivered on the text search alone.
            return List.of(SecondCheck.Seen.unread(SecondCheck.MODEL_NOT_ASKED));
        }
    }

    private static boolean onlyUnread(List<SecondCheck.Seen> seen) {
        // Task 0196: a page read in part (the answer looped) is not asked again: its page check stays.
        return seen.size() == 1 && seen.get(0).type() == null
                && !com.securedoc.platform.domain.vision.VisionPageResult.READ_IN_PART.equals(seen.get(0).reason());
    }

    /** The pages that were pictures in the original: routed to vision, or read by OCR for routing. */
    private Set<Integer> picturePages(TenantId tenantId, DocumentId documentId) {
        if (routes == null) return Set.of();
        return routes.findByDocument(tenantId, documentId).stream()
                .filter(r -> r.vision() || r.ocrConfidence() != null)
                .map(com.securedoc.platform.domain.vision.PageRoute::page)
                .collect(Collectors.toCollection(java.util.TreeSet::new));
    }

    /**
     * Task 0119: when the check runs. {@code BEFORE_REVIEW}: before a case's first stop for a person, on a trial file in
     * which the findings still waiting for a person are covered as proposed, so that every item for a page is shown in
     * one review. {@code BEFORE_KEEPING}: on the finished file, before it is kept.
     */
    public enum Moment { BEFORE_REVIEW, BEFORE_KEEPING }

    /**
     * @param pagesToCheck       one per page, unlocated, with its kinds; never a value
     * @param leftOnCheckedPages task 0119: pages a person finished on which a value is still found; our defect
     * @param pagesReread        task 0119: pages read again with OCR (and the vision model where it reads them)
     */
    public record Result(int pagesChecked, int pagesSkipped, List<Finding> pagesToCheck,
                         Set<Integer> leftOnCheckedPages, int pagesReread, Set<Integer> readClean,
                         int barcodesUnreadable) {
        public Result(int pagesChecked, int pagesSkipped, List<Finding> pagesToCheck, Set<Integer> leftOnCheckedPages,
                      int pagesReread, Set<Integer> readClean) {
            this(pagesChecked, pagesSkipped, pagesToCheck, leftOnCheckedPages, pagesReread, readClean, 0);
        }

        public Result(int pagesChecked, int pagesSkipped, List<Finding> pagesToCheck) {
            this(pagesChecked, pagesSkipped, pagesToCheck, Set.of(), 0, Set.of());
        }

        public Result(int pagesChecked, int pagesSkipped, List<Finding> pagesToCheck, Set<Integer> leftOnCheckedPages,
                      int pagesReread) {
            this(pagesChecked, pagesSkipped, pagesToCheck, leftOnCheckedPages, pagesReread, Set.of());
        }

        /**
         * Task 0316: {@code readClean} is the pages read again (OCR, and vision where it reads them) on which no reader
         * held anything at all, before any held item was set aside for a waiting finding or a person's earlier word.
         */
        public Result {
            pagesToCheck = List.copyOf(pagesToCheck);
            leftOnCheckedPages = Set.copyOf(leftOnCheckedPages);
            readClean = Set.copyOf(readClean);
        }

        public String auditDetail() {
            return "Final check: pages=" + pagesChecked + ", checkedByAPersonBefore=" + pagesSkipped
                    + ", pagesToCheck=" + pagesToCheck.size()
                    + (pagesToCheck.isEmpty() ? "" : ", found=[" + pagesToCheck.stream().limit(MAX_PAGES_NAMED)
                            .map(f -> "p" + f.location().pageNumber() + ":" + f.detectorSource().version()
                                    .replace(',', '+'))
                            .collect(Collectors.joining(" ")) + "]")
                    + ", readAgain=" + pagesReread
                    + (barcodesUnreadable == 0 ? "" : ", barcodesUnreadable=" + barcodesUnreadable)
                    + (leftOnCheckedPages.isEmpty() ? "" : ", leftOnCheckedPages=[" + leftOnCheckedPages.stream()
                            .sorted().limit(MAX_PAGES_NAMED).map(p -> "p" + p).collect(Collectors.joining(" ")) + "]");
        }
    }

    /** The kinds a page was sent to a person for; null when the final check did not send it. */
    public static List<String> kindsOf(Finding finding) {
        if (finding.entityType() != EntityType.UNREAD_PAGE || finding.detectorSource() == null
                || !SOURCE.equals(finding.detectorSource().detectorName())) return null;
        return List.of(finding.detectorSource().version().split(","));
    }

    /**
     * As before task 0119: the pages a person checked are those of a dismissed page check; on the finished file.
     *
     * @param dismissed    what a person decided to keep visible, and the pages a person checked
     * @param keptByPerson the text of those that have one; in memory only
     */
    public Result run(TenantId tenantId, DocumentId documentId, TenantRedactionPolicy policy,
                      SecondCheck.Finished finished, List<RedactionTarget> targets, List<Finding> dismissed,
                      List<String> keptByPerson) {
        Set<Integer> checked = dismissed.stream()
                .filter(f -> f.entityType() == EntityType.UNREAD_PAGE && !f.location().hasBoundingBox()
                        && !NotPlacedPageCheck.is(f))
                .map(f -> f.location().pageNumber()).collect(Collectors.toSet());
        return run(tenantId, documentId, policy, finished, targets, dismissed, keptByPerson, checked, List.of(),
                Moment.BEFORE_KEEPING, null);
    }

    /**
     * Task 0119 (owner, 2026-11-28): (a) the quick search of every page's stored text, always; (b) where the entity has
     * it on (default), OCR and the vision model read again the picture pages no person looked at in this case; (c) the
     * pages a person finished are never read again. A value the quick search still finds on a page a person finished
     * is our defect: the page is named in {@link Result#leftOnCheckedPages()}; task 0131 (owner): it also goes back to a
     * person in {@link Result#pagesToCheck()} instead of the document stopping.
     *
     * @param seenByAPerson the pages a person finished in this case (before review: also the pages a person will see)
     * @param waiting       before review: the findings still waiting for a person (an unlocated one is no hit again)
     * @param readings      the vision readings of this file, shared with the second check; null: none shared
     */
    /**
     * As the run below, with the digits of the document's SSN and ITIN findings from detection (any status), asked only
     * when a business-number hit is to be let go (with other-label-beats-shape on).
     */
    public Result run(TenantId tenantId, DocumentId documentId, TenantRedactionPolicy policy,
                      SecondCheck.Finished finished, List<RedactionTarget> targets, List<Finding> dismissed,
                      List<String> keptByPerson, Set<Integer> seenByAPerson, List<Finding> waiting, Moment moment,
                      Map<Integer, com.securedoc.platform.domain.vision.VisionPageResult> readings,
                      java.util.function.Supplier<Set<String>> detectedSsnDigits) {
        return run(tenantId, documentId, policy, finished, targets, dismissed, keptByPerson, seenByAPerson, waiting,
                moment, readings, detectedSsnDigits, null);
    }

    /** As below, with detection's releases (design chat 16:41; null: none, nothing let go). */
    public Result run(TenantId tenantId, DocumentId documentId, TenantRedactionPolicy policy,
                      SecondCheck.Finished finished, List<RedactionTarget> targets, List<Finding> dismissed,
                      List<String> keptByPerson, Set<Integer> seenByAPerson, List<Finding> waiting, Moment moment,
                      Map<Integer, com.securedoc.platform.domain.vision.VisionPageResult> readings,
                      java.util.function.Supplier<Set<String>> detectedSsnDigits,
                      java.util.function.Function<Set<Integer>, Map<Integer, TextExtractionPort.PageText>> originalPages,
                      java.util.function.Supplier<List<Released>> released) {
        java.util.function.Supplier<List<Released>> before = RELEASED.get();
        RELEASED.set(released);
        try {
            return run(tenantId, documentId, policy, finished, targets, dismissed, keptByPerson, seenByAPerson, waiting,
                    moment, readings, detectedSsnDigits, originalPages);
        } finally {
            if (before == null) RELEASED.remove(); else RELEASED.set(before);
        }
    }

    /** As above, with the original's pages read on request (W10 cause 4; null: none, the page before as finished). */
    public Result run(TenantId tenantId, DocumentId documentId, TenantRedactionPolicy policy,
                      SecondCheck.Finished finished, List<RedactionTarget> targets, List<Finding> dismissed,
                      List<String> keptByPerson, Set<Integer> seenByAPerson, List<Finding> waiting, Moment moment,
                      Map<Integer, com.securedoc.platform.domain.vision.VisionPageResult> readings,
                      java.util.function.Supplier<Set<String>> detectedSsnDigits,
                      java.util.function.Function<Set<Integer>, Map<Integer, TextExtractionPort.PageText>> originalPages) {
        java.util.function.Supplier<Set<String>> before = DETECTED_SSN_DIGITS.get();
        var originalsBefore = ORIGINAL_PAGES.get();
        DETECTED_SSN_DIGITS.set(detectedSsnDigits);
        // Read once per run: the page before and the labels under covers may both ask for the same page.
        ORIGINAL_PAGES.set(originalPages == null ? null : readOnce(originalPages));
        try {
            return run(tenantId, documentId, policy, finished, targets, dismissed, keptByPerson, seenByAPerson, waiting,
                    moment, readings);
        } finally {
            if (before == null) DETECTED_SSN_DIGITS.remove(); else DETECTED_SSN_DIGITS.set(before);
            if (originalsBefore == null) ORIGINAL_PAGES.remove(); else ORIGINAL_PAGES.set(originalsBefore);
        }
    }

    public Result run(TenantId tenantId, DocumentId documentId, TenantRedactionPolicy policy,
                      SecondCheck.Finished finished, List<RedactionTarget> targets, List<Finding> dismissed,
                      List<String> keptByPerson, Set<Integer> seenByAPerson, List<Finding> waiting, Moment moment,
                      Map<Integer, com.securedoc.platform.domain.vision.VisionPageResult> readings) {
        // Task 0181: in the development debug trace, the final check's steps and pictures are its own.
        String phaseBefore = DebugTrace.phase("finalCheck");
        try {
            return checked(tenantId, documentId, policy, finished, targets, dismissed, keptByPerson, seenByAPerson,
                    waiting, moment, readings);
        } finally {
            DebugTrace.phase(phaseBefore);
        }
    }

    private Result checked(TenantId tenantId, DocumentId documentId, TenantRedactionPolicy policy,
                           SecondCheck.Finished finished, List<RedactionTarget> targets, List<Finding> dismissed,
                           List<String> keptByPerson, Set<Integer> seenByAPerson, List<Finding> waiting, Moment moment,
                           Map<Integer, com.securedoc.platform.domain.vision.VisionPageResult> readings) {
        long started = System.nanoTime();
        List<TextExtractionPort.PageText> stored;
        try (InputStream in = finished.open()) {
            stored = extraction.extractTextLayer(in, "application/pdf").pages();
        } catch (IOException e) {
            throw new IllegalStateException("The finished file could not be read for the final check");
        }
        if (DebugTrace.on()) {
            for (TextExtractionPort.PageText page : stored) {
                DebugTracePages.read("reading.finishedTextLayer", page, null);
            }
        }
        Set<String> kept = keptByPerson.stream().map(RedactedValues::comparable)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> own = ownValuesOf(tenantId, documentId);

        // (a) Every page's stored text.
        List<Held> found = new ArrayList<>(search(stored, policy, targets, dismissed, kept, own, Reader.RULES));

        // (b) Picture pages no person looked at: OCR again, and the vision model where it reads them. Owner guardrail
        // 14 Dec 15:52 (switch on): before keeping, the pages a person looked at too.
        boolean personPagesToo = everyPage && moment == Moment.BEFORE_KEEPING;
        Set<Integer> pictures = picturePages(tenantId, documentId);
        Set<Integer> reread = new java.util.TreeSet<>();
        if (policy.finalCheckReread()) {
            for (TextExtractionPort.PageText page : stored) {
                boolean picture = pictures.contains(page.pageNumber()) || page.text().strip().length() < LITTLE_TEXT;
                if (picture && (personPagesToo || !seenByAPerson.contains(page.pageNumber()))) reread.add(page.pageNumber());
            }
        }
        int visionPages = 0;
        List<TextExtractionPort.PageText> readAgain = List.of();
        if (!reread.isEmpty()) {
            List<TextExtractionPort.PageText> read;
            try (InputStream in = finished.open()) {
                // Task 0194: by OCR, never the finished page's searchable layer (the burn's own OCR: v6d-16 lost a row).
                // Task 0218: always the standard reading; the safety net never depends on the platform's reading.
                read = com.securedoc.platform.application.reading.ReadingScope.standard(
                        () -> extraction.extractByOcr(in, "application/pdf", reread)).pages();
            } catch (IOException e) {
                throw new IllegalStateException("The finished file could not be read for the final check");
            }
            found.addAll(search(read, policy, targets, dismissed, kept, own, Reader.OCR_RULES));
            readAgain = read;
            boolean vision = this.vision != null && policy.vision().enabled() && !visionOffForTests.getAsBoolean();
            // Task 0232 (design chat 5 Dec 22:33): with the Python reading on, every page read again is read with it too,
            // and its rules hold what either reading finds left readable (a value held twice at one place is held once).
            // Never fewer holds than the standard reading alone: its holds above stand whatever this reading says.
            Map<Integer, TextExtractionPort.PageText> other = otherReading(finished, reread);
            if (!other.isEmpty()) {
                List<Held> byOther = search(new ArrayList<>(other.values()), policy, targets, dismissed, kept, own,
                        Reader.OCR_RULES);
                if (DebugTrace.on()) {
                    for (Held h : byOther) {
                        DebugTrace.record(h.page(), "otherReading.held", DebugTrace.data("kind", h.code(),
                                "reason", h.reason()));
                    }
                }
                found.addAll(byOther);
            }
            for (TextExtractionPort.PageText page : read) {
                if (!vision || !pictures.contains(page.pageNumber())) continue;
                visionPages++;
                TextExtractionPort.PageText otherWords = other.get(page.pageNumber());
                List<SecondCheck.Seen> seen = readFinishedPage(page, otherWords, policy, finished, targets, dismissed,
                        readings, own);
                // The model now and then gives an answer that can't be used (seen on handwritten pages); asked once more.
                if (onlyUnread(seen)) {
                    seen = readFinishedPage(page, otherWords, policy, finished, targets, dismissed, null, own);
                }
                for (SecondCheck.Seen item : seen) {
                    // Task 0210: a page check keeps its cause (READ_IN_PART, ITEMS_NOT_PLACED, ...) for the log and finding.
                    found.add(item.type() == null || item.box() == null
                            ? new Held(page.pageNumber(), null, item.code(), null, item.reason(), null, Reader.VISION,
                                    false)
                            : new Held(page.pageNumber(), item.type(), item.code(), item.box(),
                                    item.reason() == null ? FindingPlacement.LEFT_READABLE : item.reason(),
                                    item.labelWords(), Reader.VISION, false));
                }
            }
        }

        // (c) A barcode on any page of the finished file whose text holds a value of an on kind, and a
        // machine-readable zone whose second row still shows its dates, are held for a person (fail closed).
        int[] barcodesUnreadable = {0};
        found.addAll(idCodesLeft(tenantId, documentId, policy, finished, stored, readAgain, barcodesUnreadable));

        List<Finding> toCheck = new ArrayList<>();
        Set<Integer> leftOnChecked = new java.util.TreeSet<>();
        Map<Reader, Integer> byReader = new java.util.EnumMap<>(Reader.class);
        int[] wideHeld = {0};
        Map<Integer, List<Held>> byPage = once(found).stream()
                .collect(Collectors.groupingBy(Held::page, TreeMap::new, Collectors.toList()));
        byPage.forEach((page, values) -> {
            // The kinds a person was shown on a page check of this page and let stand are kept, as a dismissed value.
            Set<String> letStand = new java.util.HashSet<>();
            dismissed.stream().filter(f -> f.location().pageNumber() == page && !f.location().hasBoundingBox())
                    .map(f -> kindsOf(f) != null ? kindsOf(f) : SecondCheck.kindsOf(f)).filter(Objects::nonNull)
                    .forEach(letStand::addAll);
            // Task 0225 (ii): a dismissed "not placed" page check (detection's too) lets its own cause stand on a re-read.
            if (dismissed.stream().anyMatch(f -> f.location().pageNumber() == page && NotPlacedPageCheck.is(f))) {
                letStand.add(SecondCheck.UNREAD_CODE);
            }
            // Owner guardrail 14 Dec 15:52: a page whose page check a person cleared, read again before keeping, does
            // not come back only because this check could not read it either (the person read it); its values still do.
            if (personPagesToo && clearedPageCheck(dismissed, page)) letStand.add(SecondCheck.UNREAD_CODE);
            List<Held> left = new ArrayList<>(values.stream().filter(h -> !letStand.contains(h.code())).toList());
            if (moment == Moment.BEFORE_REVIEW) {
                // A value a waiting finding has no place for yet is shown with that finding already; one at the place
                // of a waiting finding of its kind is that finding.
                Set<String> shown = waiting.stream().filter(f -> f.location().pageNumber() == page
                                && !f.location().hasBoundingBox())
                        .map(f -> CODES.get(f.entityType())).filter(Objects::nonNull).collect(Collectors.toSet());
                left.removeIf(h -> shown.contains(h.code()) || (h.box() != null && waiting.stream().anyMatch(f ->
                        f.entityType() == h.type() && f.location().pageNumber() == page && f.location().hasBoundingBox()
                                && overlap(f.location().boundingBox(), h.box()) >= SAME_PLACE)));
            } else if (!left.isEmpty() && seenByAPerson.contains(page)) {
                // Task 0131 (owner): still our defect and named as such, but the page goes back to a person instead of
                // the whole document failing (was LV-RED-002).
                leftOnChecked.add(page);
            }
            if (left.isEmpty()) return;
            // Task 0165 (DET-22): a value with a place is held as itself: its kind, its box and the reason a person
            // decides. Without a place (no word positions, a page the model could not read) the page is held.
            Set<String> unplaced = new LinkedHashSet<>();
            String[] cause = {null};
            for (Held h : left) {
                if (h.wide()) wideHeld[0]++;
                else byReader.merge(h.reader(), 1, Integer::sum);
                if (DebugTrace.on()) {
                    DebugTrace.record(page, "held", DebugTrace.data("kind", h.code(), "reason", h.reason(),
                            "reader", h.logged(), "labelWords", h.labelWords(), "moment", String.valueOf(moment),
                            "box", h.box() == null ? null : List.of(h.box().left(), h.box().top(), h.box().width(),
                                    h.box().height())));
                    if (h.box() != null) {
                        DebugTrace.box(page, "final-check", h.code() + " " + h.reason(), h.box().left(), h.box().top(),
                                h.box().width(), h.box().height());
                    }
                }
                // Codes only, never a value.
                log.warn("FINAL_CHECK_HELD document={} moment={} page={} kind={} reason={} reader={} place={}",
                        documentId, moment, page, h.code(), h.reason(), h.logged(), h.box() == null ? "PAGE" : "BOX");
                if (h.box() == null) {
                    unplaced.add(h.code());
                    if (cause[0] == null) cause[0] = h.reason();
                }
                else toCheck.add(heldValue(tenantId, documentId, h));
            }
            if (!unplaced.isEmpty()) {
                Finding pageCheck = Finding.create(tenantId, documentId, EntityType.UNREAD_PAGE,
                        FindingLocation.unlocated(page), Confidence.of(0.0), new DetectorSource(SOURCE, inOrder(unplaced)),
                        FindingOrigin.of(DetectionPath.PAGE_CHECK, List.of()));
                // Task 0210 (design chat 14:10): the page check names its cause for the person, as detection's do.
                if (cause[0] != null) {
                    pageCheck.applyPlacement(FindingPlacement.forPerson(FindingPlacement.Reader.PAGE_CHECK,
                            FindingPlacement.Method.CHECK, FindingPlacement.How.PAGE, cause[0]));
                }
                toCheck.add(pageCheck);
            }
        });
        int skipped = (int) stored.stream().filter(p -> seenByAPerson.contains(p.pageNumber())).count();
        if (DebugTrace.on()) {
            for (TextExtractionPort.PageText page : stored) {
                DebugTrace.record(page.pageNumber(), "result", DebugTrace.data("moment", String.valueOf(moment),
                        "held", byPage.getOrDefault(page.pageNumber(), List.of()).size(),
                        "readAgain", reread.contains(page.pageNumber()),
                        "checkedByAPerson", seenByAPerson.contains(page.pageNumber())));
            }
        }
        // Counts only.
        log.info("FINAL_CHECK_COMPLETED document={} moment={} pages={} checkedByAPerson={} readAgain={} visionPages={} "
                        + "pagesToCheck={} heldByRules={} heldByOcrRules={} heldByVision={} heldByWide={} "
                        + "leftOnCheckedPages={} durationMs={}", documentId, moment, stored.size(), skipped, reread.size(),
                visionPages, toCheck.size(), byReader.getOrDefault(Reader.RULES, 0),
                byReader.getOrDefault(Reader.OCR_RULES, 0), byReader.getOrDefault(Reader.VISION, 0), wideHeld[0],
                leftOnChecked.size(),
                (System.nanoTime() - started) / 1_000_000L);
        // Task 0316: read again, and nothing held on the page by any reader (the strictest sense of clean).
        Set<Integer> readClean = new java.util.TreeSet<>(reread);
        readClean.removeAll(byPage.keySet());
        return new Result(stored.size(), skipped, toCheck, leftOnChecked, reread.size(), readClean, barcodesUnreadable[0]);
    }

    /**
     * The holds of step (c). Every page's text (and the text read again) is searched for a machine-readable zone's
     * second row whose dates still parse. With the barcode check, every page of the finished file is drawn and decoded:
     * see {@link #barcodeCheck} for what holds a page. Values and decoded text are never logged; formats and kinds are.
     */
    private List<Held> idCodesLeft(TenantId tenantId, DocumentId documentId, TenantRedactionPolicy policy,
                                   SecondCheck.Finished finished, List<TextExtractionPort.PageText> stored,
                                   List<TextExtractionPort.PageText> readAgain, int[] unreadable) {
        List<Held> out = new ArrayList<>();
        for (TextExtractionPort.PageText page : stored) {
            if (MrzDates.readable(page.text())) out.add(mrzDateHeld(page, Reader.RULES));
        }
        for (TextExtractionPort.PageText page : readAgain) {
            if (MrzDates.readable(page.text())) out.add(mrzDateHeld(page, Reader.OCR_RULES));
        }
        if (!barcodeCheck) return out;
        Set<EntityType> on = policy == null ? Set.of() : policy.enabledEntityTypes();
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneOffset.UTC);
        Set<String> markers = markersOf(tenantId);
        Set<Integer> ids = null;
        boolean idsKnown = false;
        for (TextExtractionPort.PageText text : stored) {
            int page = text.pageNumber();
            String reason = null;
            try {
                if (images == null) throw new IOException("Barcodes are not read: no page images");
                List<com.securedoc.platform.application.port.out.PageImagePort.Barcode> codes;
                try (InputStream in = finished.open()) {
                    codes = images.decodingBarcodes(in, page);
                }
                Set<EntityType> kinds = java.util.EnumSet.noneOf(EntityType.class);
                Set<String> formats = new java.util.TreeSet<>();
                for (var code : codes == null ? List.<com.securedoc.platform.application.port.out.PageImagePort.Barcode>of() : codes) {
                    if (code == null || code.text() == null || markers.contains(code.text().strip())) continue;
                    Set<EntityType> inCode = BarcodeValues.onKindsIn(code.text(), on, today);
                    if (!inCode.isEmpty()) {
                        kinds.addAll(inCode);
                        formats.add(code.format());
                    }
                }
                if (!kinds.isEmpty()) {
                    reason = BARCODE_DECODES;
                    log.warn("FINAL_CHECK_BARCODE_DECODES document={} page={} formats={} kinds={}", documentId, page,
                            String.join(",", formats), kinds);
                }
            } catch (IOException | RuntimeException notDecoded) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new IllegalStateException("The final check was interrupted");
                }
                if (!idsKnown) {
                    ids = idPagesOf(tenantId, documentId);
                    idsKnown = true;
                }
                if (ids == null || ids.contains(page)) {
                    log.warn("FINAL_CHECK_BARCODE_NOT_CHECKED document={} page={} reason={}", documentId, page,
                            notDecoded.getClass().getSimpleName());
                    reason = BARCODE_NOT_CHECKED;
                } else {
                    log.info("FINAL_CHECK_BARCODE_UNREADABLE document={} page={} reason={}", documentId, page,
                            notDecoded.getClass().getSimpleName());
                    unreadable[0]++;
                }
            }
            if (reason != null) out.add(new Held(page, null, "ID", null, reason, null, Reader.RULES, false));
        }
        return out;
    }

    /** The entity's routing markers, exactly as its rules write them; none where they can't be read (nothing let stay). */
    private Set<String> markersOf(TenantId tenantId) {
        try {
            Set<String> markers = routingMarkers.apply(tenantId);
            return markers == null ? Set.of() : markers.stream().filter(Objects::nonNull).map(String::strip)
                    .filter(m -> !m.isEmpty()).collect(Collectors.toSet());
        } catch (RuntimeException unreadable) {
            if (Thread.currentThread().isInterrupted()) throw unreadable;
            log.warn("FINAL_CHECK_ROUTING_MARKERS_UNREAD tenant={} reason={}", tenantId,
                    unreadable.getClass().getSimpleName());
            return Set.of();
        }
    }

    /** The pages with an ID kind finding; null where that can't be read (every page then counts as one). */
    private Set<Integer> idPagesOf(TenantId tenantId, DocumentId documentId) {
        try {
            return idPages.apply(tenantId, documentId);
        } catch (RuntimeException unreadable) {
            if (Thread.currentThread().isInterrupted()) throw unreadable;
            return null;
        }
    }

    /**
     * Task 0316: a SHA-256 of each named page's image (as the vision reading sees it) in the file; a page that cannot be
     * drawn has none, and so counts as changed (read again). Never the page's text or a value.
     */
    public Map<Integer, String> imageFingerprints(SecondCheck.Finished file, Set<Integer> pages) {
        Map<Integer, String> out = new TreeMap<>();
        if (images == null || pages == null) return out;
        for (int page : pages) {
            try (InputStream in = file.open()) {
                byte[] png = images.render(in, page, com.securedoc.platform.application.port.out.VisionModelPort
                        .IMAGE_LONG_SIDE).png();
                java.security.MessageDigest sha = java.security.MessageDigest.getInstance("SHA-256");
                out.put(page, java.util.HexFormat.of().formatHex(sha.digest(png)));
            } catch (IOException | RuntimeException | java.security.NoSuchAlgorithmException notDrawn) {
                // Fail closed: no fingerprint, the page is read again.
            }
        }
        return out;
    }

    /** Task 0165 (item 3): which reader of the finished file raised an alarm; logged as a code. */
    public enum Reader { RULES, OCR_RULES, VISION }

    /**
     * Task 0165: one value still readable. {@code type} null: a page the vision model could not read. {@code box} null:
     * no place known. {@code reason}: why a person decides (the rule's code, or {@code LEFT_READABLE}). No value text.
     */
    /**
     * A machine-readable zone's readable date of birth, held. With {@link #mrzHoldBox} and the row's words placed on the
     * page, it is held as a date of birth at the row's box, so a person's yes covers the row; otherwise, or with no box,
     * as a page to check.
     */
    private Held mrzDateHeld(TextExtractionPort.PageText page, Reader reader) {
        int[] at = mrzHoldBox ? MrzDates.place(page.text()) : null;
        Optional<BoundingBox> box = at == null ? Optional.empty()
                : FindingLocationMapper.resolveBoundingBox(page, at[0], at[1], "final-check");
        if (box.isPresent()) {
            DebugTrace.record(page.pageNumber(), "finalCheck.mrzHoldBox", DebugTrace.data("reader", reader.name()));
            return new Held(page.pageNumber(), EntityType.DATE_OF_BIRTH, "DOB", box.get(), MRZ_DATE_READABLE, null,
                    reader, false);
        }
        return new Held(page.pageNumber(), null, "DOB", null, MRZ_DATE_READABLE, null, reader, false);
    }

    /** A readable MRZ date of birth is held at its row's box ({@code securedoc.redaction.mrz-hold-box.enabled}). */
    private boolean mrzHoldBox;

    public FinalPatternCheck withMrzHoldBox(boolean on) {
        this.mrzHoldBox = on;
        return this;
    }

    private record Held(int page, EntityType type, String code, BoundingBox box, String reason, String labelWords,
                        Reader reader, boolean wide) {
        /** Task 0180: the reader as logged; the wide net's holds log {@value #WIDE_READER}, so its cost is counted apart. */
        String logged() {
            return wide ? WIDE_READER : reader.name();
        }
    }

    /** Task 0180: how the wide net's holds are logged. */
    static final String WIDE_READER = "final-check-wide";

    /**
     * A value two readers found at one place is held once, as the first reader found it. Task 0180: the wide net comes
     * last, so a value another reader holds (the rules, or 0176's vision reading of a last four) is held as that reader
     * found it, and the wide net counts only what no other reader holds.
     */
    private static List<Held> once(List<Held> found) {
        List<Held> out = new ArrayList<>();
        List<Held> ordered = new ArrayList<>(found);
        ordered.sort(Comparator.comparing(Held::wide));
        for (Held h : ordered) {
            boolean known = out.stream().anyMatch(o -> o.page() == h.page() && Objects.equals(o.code(), h.code())
                    && o.type() == h.type()
                    && (o.box() == null || h.box() == null ? o.box() == h.box() : overlap(o.box(), h.box()) >= SAME_PLACE));
            if (!known) out.add(h);
        }
        return out;
    }

    /**
     * Task 0165 (DET-22): a value left readable, as a finding of its kind with its box and no text span (so the redaction
     * verification never reads a value for it). It waits for a person: confirmed, it is covered on the next redaction;
     * dismissed, it is kept, as any value a person keeps.
     */
    private static Finding heldValue(TenantId tenantId, DocumentId documentId, Held h) {
        Finding finding = Finding.create(tenantId, documentId, h.type(), FindingLocation.withBounds(h.page(), 0, 0,
                        h.box()), Confidence.of(0.0), new DetectorSource(SOURCE, h.code()),
                FindingOrigin.of(DetectionPath.PAGE_CHECK, List.of()));
        boolean model = h.reader() == Reader.VISION;
        finding.applyPlacement(FindingPlacement.forPerson(
                model ? FindingPlacement.Reader.VISION : h.reader() == Reader.OCR_RULES ? FindingPlacement.Reader.OCR
                        : FindingPlacement.Reader.PDF_TEXT,
                model ? FindingPlacement.Method.AI_MODEL : FindingPlacement.Method.PATTERN,
                model ? FindingPlacement.How.MODEL_BOX : FindingPlacement.How.READER_WORDS, h.reason())
                .decided(null, h.labelWords()));
        return finding;
    }

    /** The original's pages, each read at most once however often asked. */
    private static java.util.function.Function<Set<Integer>, Map<Integer, TextExtractionPort.PageText>> readOnce(
            java.util.function.Function<Set<Integer>, Map<Integer, TextExtractionPort.PageText>> read) {
        Map<Integer, TextExtractionPort.PageText> had = new java.util.HashMap<>();
        Set<Integer> asked = new java.util.HashSet<>();
        return numbers -> {
            Set<Integer> missing = new java.util.TreeSet<>(numbers);
            missing.removeAll(asked);
            if (!missing.isEmpty()) {
                Map<Integer, TextExtractionPort.PageText> got = read.apply(missing);
                asked.addAll(missing);
                if (got != null) had.putAll(got);
            }
            Map<Integer, TextExtractionPort.PageText> out = new java.util.HashMap<>();
            for (int n : numbers) if (had.containsKey(n)) out.put(n, had.get(n));
            return out;
        };
    }

    /**
     * Each of {@code pages} with a cover, its words followed by the original's words that stand under its covers and
     * hold letters and no digit (a label: "CSC", "Social Security Number"), at their places. They come after the page's
     * own text, so every offset into the finished page is unchanged, and the caller keeps no value read on them. Pages
     * with no cover, no such word, or no original given or readable are left out (read as finished).
     */
    private Map<Integer, TextExtractionPort.PageText> labelsUnderCovers(List<TextExtractionPort.PageText> pages,
                                                                        List<RedactionTarget> targets) {
        var given = ORIGINAL_PAGES.get();
        if (given == null || targets.isEmpty()) return Map.of();
        Set<Integer> covered = new java.util.TreeSet<>();
        for (TextExtractionPort.PageText page : pages) {
            int n = page.pageNumber();
            if (targets.stream().anyMatch(t -> t.pageNumber() == n)) covered.add(n);
        }
        if (covered.isEmpty()) return Map.of();
        Map<Integer, TextExtractionPort.PageText> originals;
        try {
            originals = given.apply(covered);
        } catch (RuntimeException unreadable) {
            log.warn("FINAL_CHECK_LABELS_UNDER_COVERS_NOT_READ pages={} reason={}", covered.size(),
                    unreadable.getClass().getSimpleName());
            return Map.of();
        }
        if (originals == null) return Map.of();
        Map<Integer, TextExtractionPort.PageText> out = new java.util.HashMap<>();
        for (TextExtractionPort.PageText page : pages) {
            TextExtractionPort.PageText original = originals.get(page.pageNumber());
            if (original == null || !covered.contains(page.pageNumber())) continue;
            TextExtractionPort.PageText labelled = withLabelsUnderCovers(page, original,
                    targets.stream().filter(t -> t.pageNumber() == page.pageNumber()).toList());
            if (labelled != page) out.put(page.pageNumber(), labelled);
        }
        if (!out.isEmpty()) {
            DebugTrace.record(0, "finalCheck.labelsUnderCovers", DebugTrace.data("pages", String.valueOf(out.size())));
        }
        return out;
    }

    /**
     * {@code found} less the hits that lie wholly in the words added back after a finished page's text
     * ({@code finishedLength}: each such page's own text length). Those words are labels under a cover, so a value read
     * on them alone is covered; a hit that starts on the finished text is partly readable and is kept (fail closed).
     */
    static List<SensitiveDataDetectionPort.DetectedEntity> notOnlyOnAddedLabels(
            List<SensitiveDataDetectionPort.DetectedEntity> found, Map<Integer, Integer> finishedLength) {
        return found.stream().filter(e -> !finishedLength.containsKey(e.pageNumber())
                || e.startOffset() < finishedLength.get(e.pageNumber())).toList();
    }

    /**
     * {@code finished} with {@code original}'s label words under {@code covers} added after its text; itself if none.
     * The added words start on a line of their own, and a word on another row than the one before starts a new line, so
     * text rules never read the finished page's last word or another row's words as one phrase with a label.
     */
    static TextExtractionPort.PageText withLabelsUnderCovers(TextExtractionPort.PageText finished,
                                                             TextExtractionPort.PageText original,
                                                             List<RedactionTarget> covers) {
        StringBuilder text = new StringBuilder(finished.text());
        List<TextExtractionPort.TextSpan> spans = new ArrayList<>(finished.spans());
        TextExtractionPort.TextSpan previous = null;
        for (TextExtractionPort.TextSpan w : original.spans()) {
            if (w.startOffset() < 0 || w.endOffset() > original.text().length() || w.endOffset() <= w.startOffset()) {
                continue;
            }
            String word = original.text().substring(w.startOffset(), w.endOffset());
            if (word.chars().anyMatch(Character::isDigit) || word.chars().noneMatch(Character::isLetter)) continue;
            if (covers.stream().noneMatch(c -> under(w, c))) continue;
            text.append(previous == null || !sameRow(previous, w) ? '\n' : ' ');
            previous = w;
            int start = text.length();
            text.append(word);
            spans.add(new TextExtractionPort.TextSpan(start, text.length(), w.left(), w.top(), w.width(), w.height(),
                    w.confidence()));
        }
        if (text.length() == finished.text().length()) return finished;
        return new TextExtractionPort.PageText(finished.pageNumber(), finished.width(), finished.height(),
                text.toString(), spans, finished.visualRegions(), finished.source(), finished.sourceConfidence());
    }

    /** Two words on one row: their middles are less than half a word's height apart. */
    private static boolean sameRow(TextExtractionPort.TextSpan a, TextExtractionPort.TextSpan b) {
        double middleA = a.top() + a.height() / 2, middleB = b.top() + b.height() / 2;
        return Math.abs(middleA - middleB) < Math.min(a.height(), b.height()) / 2;
    }

    private static boolean under(TextExtractionPort.TextSpan w, RedactionTarget cover) {
        double area = w.width() * w.height();
        if (area <= 0) return false;
        double across = Math.min(w.left() + w.width(), cover.left() + cover.width()) - Math.max(w.left(), cover.left());
        double down = Math.min(w.top() + w.height(), cover.top() + cover.height()) - Math.max(w.top(), cover.top());
        return across > 0 && down > 0 && across * down / area >= UNDER_A_COVER;
    }

    /** Task 0147: the kinds a case's own number can be taken for (as in detection). */
    private static final Set<EntityType> ID_LIKE = java.util.EnumSet.of(EntityType.BANK_ACCOUNT_NUMBER,
            EntityType.BANK_ROUTING_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER, EntityType.SSN,
            EntityType.ITIN, EntityType.NATIONAL_ID_NUMBER); // ITIN: task 0165, as in detection since task 0163 (audit bug 4)

    /** Less than this much stored text: the page is a picture in the finished file (a redacted page is one). */
    private static final int LITTLE_TEXT = 20;

    /**
     * The rule reader on these pages, less what is kept on purpose. Task 0165 (E5, D9): the reader decides with 0162's
     * own-label rule (it returns only values to cover or for a person, with the reason); nothing here decides by a
     * number or a second shape gate (which dropped written-out dates, MRZ dates and labelled last fours, 0160 F6-F8).
     */
    /**
     * A label at the foot of the page before may own the first number of a page when no value of its kind follows it
     * there. On the finished page before, that label's own value is covered and gone, so the label looks free and would
     * cross to a number on the next page. So the rules run again on each page n holding a hit, with the original page
     * n-1 (before the covers) in place of the finished one: a label whose value was there is spent, an unspent label
     * still crosses. Only page n's results are kept. Not given, unreadable or blank: page n's hits as found.
     */
    private List<SensitiveDataDetectionPort.DetectedEntity> pageBeforeFromOriginal(
            List<SensitiveDataDetectionPort.DetectedEntity> found, List<SensitiveDataDetectionPort.PageInput> inputs) {
        var given = ORIGINAL_PAGES.get();
        if (given == null) return found;
        Map<Integer, SensitiveDataDetectionPort.PageInput> inputByNumber = new LinkedHashMap<>();
        for (SensitiveDataDetectionPort.PageInput input : inputs) inputByNumber.put(input.pageNumber(), input);
        java.util.TreeSet<Integer> hitPages = new java.util.TreeSet<>();
        for (SensitiveDataDetectionPort.DetectedEntity e : found) {
            if (e.pageNumber() > 1 && inputByNumber.containsKey(e.pageNumber())) hitPages.add(e.pageNumber());
        }
        if (hitPages.isEmpty()) return found;
        Set<Integer> before = new java.util.TreeSet<>();
        for (int n : hitPages) before.add(n - 1);
        Map<Integer, TextExtractionPort.PageText> originals;
        try {
            originals = given.apply(before);
        } catch (RuntimeException unreadable) {
            log.warn("FINAL_CHECK_PAGE_BEFORE_NOT_READ pages={} reason={}", before.size(),
                    unreadable.getClass().getSimpleName());
            return found;
        }
        if (originals == null) return found;
        Map<Integer, List<SensitiveDataDetectionPort.DetectedEntity>> again = new java.util.HashMap<>();
        for (int n : hitPages) {
            TextExtractionPort.PageText original = originals.get(n - 1);
            if (original == null || original.text().isBlank()) continue;
            again.put(n, patterns.detect(List.of(
                    new SensitiveDataDetectionPort.PageInput(n - 1, original.text(),
                            original.spans() == null ? List.of() : original.spans()),
                    inputByNumber.get(n))).entities().stream().filter(e -> e.pageNumber() == n).toList());
        }
        if (again.isEmpty()) return found;
        List<SensitiveDataDetectionPort.DetectedEntity> out = new ArrayList<>();
        int before0 = 0;
        int after0 = 0;
        Set<Integer> placed = new java.util.HashSet<>();
        for (SensitiveDataDetectionPort.DetectedEntity e : found) {
            List<SensitiveDataDetectionPort.DetectedEntity> page = again.get(e.pageNumber());
            if (page == null) {
                out.add(e);
                continue;
            }
            before0++;
            if (placed.add(e.pageNumber())) {
                out.addAll(page);
                after0 += page.size();
            }
        }
        log.info("FINAL_CHECK_PAGE_BEFORE_FROM_ORIGINAL pages={} hits_before={} hits_after={}", again.size(), before0,
                after0);
        DebugTrace.record(0, "finalCheck.pageBeforeFromOriginal", DebugTrace.data("pages", String.valueOf(again.size()),
                "hitsBefore", String.valueOf(before0), "hitsAfter", String.valueOf(after0)));
        return out;
    }

    private List<Held> search(List<TextExtractionPort.PageText> pages, TenantRedactionPolicy policy,
                              List<RedactionTarget> targets, List<Finding> dismissed, Set<String> kept, Set<String> own,
                              Reader reader) {
        Map<Integer, List<int[]>> ownPlaces = new java.util.HashMap<>();
        Map<Integer, TextExtractionPort.PageText> byNumber = new LinkedHashMap<>();
        List<SensitiveDataDetectionPort.PageInput> inputs = new ArrayList<>();
        Map<Integer, TextExtractionPort.PageText> labelled = labelsUnderCovers ? labelsUnderCovers(pages, targets)
                : Map.of();
        Map<Integer, Integer> finishedLength = new java.util.HashMap<>();
        for (TextExtractionPort.PageText finishedPage : pages) {
            finishedLength.put(finishedPage.pageNumber(), finishedPage.text().length());
            TextExtractionPort.PageText page = labelled.getOrDefault(finishedPage.pageNumber(), finishedPage);
            byNumber.put(page.pageNumber(), page);
            if (!page.text().isBlank()) {
                // The words' places, so a label above or a column header counts as it does on the original (D4).
                inputs.add(new SensitiveDataDetectionPort.PageInput(page.pageNumber(), page.text(),
                        page.spans() == null ? List.of() : page.spans()));
            }
        }
        Releases releases = new Releases(namedKindRelease);
        Set<EntityType> searched = java.util.EnumSet.noneOf(EntityType.class);
        searched.addAll(policy.enabledEntityTypes());
        searched.addAll(RedactionCatalog.lockedKinds());

        List<Held> held = new ArrayList<>();
        List<SensitiveDataDetectionPort.DetectedEntity> found = inputs.isEmpty() ? List.of()
                : patterns.detect(inputs).entities();
        if (!found.isEmpty()) found = pageBeforeFromOriginal(found, inputs);
        if (!labelled.isEmpty() && !found.isEmpty()) found = notOnlyOnAddedLabels(found, finishedLength);
        Set<SensitiveDataDetectionPort.DetectedEntity> business = businessNumbersLetGo && !found.isEmpty()
                ? com.securedoc.platform.application.detection.service.BusinessLabelHolds.businessNumbers(found, byNumber,
                        java.time.LocalDate.now(java.time.ZoneOffset.UTC))
                : Set.of();
        if (!business.isEmpty()) business = notDetectedSsns(business, byNumber);
        if (!business.isEmpty()) {
            log.info("FINAL_CHECK_BUSINESS_NUMBERS_LET_GO count={}", business.size());
            if (DebugTrace.on()) {
                for (SensitiveDataDetectionPort.DetectedEntity b : business) {
                    DebugTrace.record(b.pageNumber(), "finalCheck.dropped.businessNumber", DebugTrace.data("kind",
                            b.entityType(), "at", "[" + b.startOffset() + "," + b.endOffset() + "]", "labelWords",
                            b.labelWords()));
                }
            }
        }
        for (SensitiveDataDetectionPort.DetectedEntity hit : found) {
            if (business.contains(hit)) continue;
            EntityType type = type(hit.entityType());
            if (type == null || !searched.contains(type) || !CODES.containsKey(type)) continue;
            // E4: a labelled last four is a value only where the entity treats it as one (as in detection).
            if (!policy.maskSsnLastFour()
                    && SensitiveDataDetectionPort.SSN_LAST_FOUR_DETECTOR.equals(hit.detectorName())) continue;
            TextExtractionPort.PageText page = byNumber.get(hit.pageNumber());
            if (page == null || hit.startOffset() < 0 || hit.endOffset() > page.text().length()) continue;
            String value = page.text().substring(hit.startOffset(), hit.endOffset());
            // Task 0147 (D14, D15): the case's own number, wherever OCR put it, is not a value left behind.
            if (ID_LIKE.contains(type) && !own.isEmpty() && com.securedoc.platform.application.detection.service
                    .CaseValuePlaces.overlaps(ownPlaces.computeIfAbsent(hit.pageNumber(), n -> com.securedoc.platform
                            .application.detection.service.CaseValuePlaces.in(page.text(), own)),
                            hit.startOffset(), hit.endOffset())) continue;
            String compared = RedactedValues.comparable(value);
            if (kept.contains(compared) || targets.stream().anyMatch(t -> t.kept() != null && t.kept().are(compared))) {
                continue;
            }
            Optional<BoundingBox> box = FindingLocationMapper.resolveBoundingBox(page, hit.startOffset(), hit.endOffset(),
                    hit.detectorName());
            if (box.isPresent() && keptByAPerson(dismissed, hit.pageNumber(), type, box.get())) continue;
            if (box.isPresent() && (type == EntityType.SSN || type == EntityType.ITIN)
                    && isReleased(releases.get(), hit.pageNumber(), type, box.get(), value)) {
                letGoAsReleased(hit.pageNumber(), type, box.get());
                continue;
            }
            held.add(new Held(hit.pageNumber(), type, CODES.get(type), box.orElse(null),
                    hit.reasonCode() == null ? FindingPlacement.LEFT_READABLE : hit.reasonCode(), hit.labelWords(),
                    reader, false));
        }
        // Task 0180: the wide net for SSNs and card numbers, after the rules (a value both find is held once, as the
        // rules found it), with the same exceptions: the case's own numbers, values a person kept.
        Set<EntityType> enabled = policy.enabledEntityTypes();
        boolean ssn = enabled.contains(EntityType.SSN);
        boolean card = enabled.contains(EntityType.CREDIT_CARD_NUMBER);
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneOffset.UTC);
        for (TextExtractionPort.PageText page : byNumber.values()) {
            for (WideNet.Hit hit : WideNet.find(page, ssn, ssn && policy.maskSsnLastFour(), card,
                    enabled.contains(EntityType.ITIN), today)) {
                String value = page.text().substring(hit.start(), hit.end());
                if (!own.isEmpty() && com.securedoc.platform.application.detection.service.CaseValuePlaces.overlaps(
                        ownPlaces.computeIfAbsent(page.pageNumber(), n -> com.securedoc.platform.application.detection
                                .service.CaseValuePlaces.in(page.text(), own)), hit.start(), hit.end())) continue;
                String compared = RedactedValues.comparable(value);
                if (kept.contains(compared) || targets.stream().anyMatch(t -> t.kept() != null && t.kept().are(compared))) {
                    continue;
                }
                Optional<BoundingBox> box = FindingLocationMapper.resolveBoundingBox(page, hit.start(), hit.end(), SOURCE);
                if (box.isPresent() && keptByAPerson(dismissed, page.pageNumber(), hit.type(), box.get())) continue;
                if (box.isPresent() && (hit.type() == EntityType.SSN || hit.type() == EntityType.ITIN)
                        && isReleased(releases.get(), page.pageNumber(), hit.type(), box.get(), value)) {
                    letGoAsReleased(page.pageNumber(), hit.type(), box.get());
                    continue;
                }
                held.add(new Held(page.pageNumber(), hit.type(), CODES.get(hit.type()), box.orElse(null),
                        FindingPlacement.SHAPE_NEAR_KIND_WORD, hit.word(), reader, true));
            }
        }
        return held;
    }

    /**
     * The business-number hits whose digits are not among detection's SSN and ITIN findings' digits; none when those
     * digits were not given or could not be read (fail closed: the hit is held as before).
     */
    private static Set<SensitiveDataDetectionPort.DetectedEntity> notDetectedSsns(
            Set<SensitiveDataDetectionPort.DetectedEntity> business, Map<Integer, TextExtractionPort.PageText> pages) {
        java.util.function.Supplier<Set<String>> given = DETECTED_SSN_DIGITS.get();
        Set<String> detected;
        try {
            detected = given == null ? null : given.get();
        } catch (RuntimeException e) {
            log.warn("FINAL_CHECK_SSN_DIGITS_NOT_READ reason={}", e.getClass().getSimpleName());
            detected = null;
        }
        if (detected == null) {
            log.info("FINAL_CHECK_BUSINESS_NUMBERS_HELD count={} reason=SSN_DIGITS_UNKNOWN", business.size());
            return Set.of();
        }
        Set<SensitiveDataDetectionPort.DetectedEntity> out = new java.util.HashSet<>();
        for (SensitiveDataDetectionPort.DetectedEntity e : business) {
            TextExtractionPort.PageText page = pages.get(e.pageNumber());
            if (page == null || e.endOffset() > page.text().length()) continue;
            String digits = page.text().substring(e.startOffset(), e.endOffset()).replaceAll("\\D", "");
            if (!digits.isEmpty() && !detected.contains(digits)) out.add(e);
        }
        return out;
    }

    /** Codes and place only, never a value. */
    private static void letGoAsReleased(int page, EntityType type, BoundingBox box) {
        log.info("FINAL_CHECK_RELEASE_HONOURED page={} kind={}", page, type);
        if (DebugTrace.on()) {
            DebugTrace.record(page, "finalCheck.releaseHonoured", DebugTrace.data("kind", type, "box",
                    List.of(box.left(), box.top(), box.width(), box.height())));
        }
    }

    private static boolean keptByAPerson(List<Finding> dismissed, int page, EntityType type, BoundingBox box) {
        return dismissed.stream().anyMatch(f -> f.entityType() == type && f.location().pageNumber() == page
                && f.location().hasBoundingBox() && overlap(f.location().boundingBox(), box) >= SAME_PLACE);
    }

    /** The shared area as a share of the smaller box. */
    private static double overlap(BoundingBox a, BoundingBox b) {
        double w = Math.min(a.left() + a.width(), b.left() + b.width()) - Math.max(a.left(), b.left());
        double h = Math.min(a.top() + a.height(), b.top() + b.height()) - Math.max(a.top(), b.top());
        if (w <= 0 || h <= 0) return 0;
        return w * h / Math.min(a.width() * a.height(), b.width() * b.height());
    }

    private static EntityType type(String name) {
        try {
            return EntityType.valueOf(name);
        } catch (IllegalArgumentException | NullPointerException unknown) {
            return null;
        }
    }

    private static String inOrder(Set<String> found) {
        List<String> ordered = allKindCodes();
        ordered.retainAll(found);
        // Task 0150: stored as the finding's detector version; cut to fit with a mark rather than fail.
        return com.securedoc.platform.domain.finding.DetectorSource.fitted(String.join(",", ordered));
    }

    /** Task 0150: every kind code the final check can name, in order (its longest detector version names them all). */
    public static List<String> allKindCodes() {
        List<String> ordered = new ArrayList<>(new LinkedHashSet<>(CODES.values()));
        // Task 0103: what the vision model can name beyond the patterns, and a page it could not read.
        ordered.add("FACE");
        ordered.add(SecondCheck.UNREAD_CODE);
        return ordered;
    }

    /** Task 0150: the detector version for these kind codes, as a final-check finding stores it. */
    public static String versionFor(Set<String> found) {
        return inOrder(found);
    }

    /** Every catalog kind with a pattern; several ID kinds share one name, as in the second check. */
    private static Map<EntityType, String> codes() {
        Map<EntityType, String> codes = new LinkedHashMap<>();
        codes.put(EntityType.SSN, "SSN");
        codes.put(EntityType.DATE_OF_BIRTH, "DOB");
        codes.put(EntityType.CREDIT_CARD_NUMBER, "CARD");
        codes.put(EntityType.CVV, "CVV");
        codes.put(EntityType.PIN, "PIN");
        codes.put(EntityType.CREDIT_SCORE, "SCORE");
        codes.put(EntityType.BANK_ACCOUNT_NUMBER, "ACCOUNT");
        codes.put(EntityType.BANK_ROUTING_NUMBER, "ROUTING");
        codes.put(EntityType.ITIN, "ID");
        codes.put(EntityType.EIN, "ID");
        codes.put(EntityType.DRIVERS_LICENSE_NUMBER, "ID");
        codes.put(EntityType.PASSPORT_NUMBER, "ID");
        codes.put(EntityType.NATIONAL_ID_NUMBER, "ID");
        return codes;
    }
}
