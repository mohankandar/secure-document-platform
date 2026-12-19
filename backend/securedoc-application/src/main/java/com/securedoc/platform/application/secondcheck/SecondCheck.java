package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.detection.decide.shapes.CardCheck;
import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.application.detection.service.BankContext;
import com.securedoc.platform.application.detection.service.CaseValuePlaces;
import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.detection.service.OcrLabelBinding;
import com.securedoc.platform.application.detection.service.VisionFindings;
import com.securedoc.platform.application.detection.service.VisionKinds;
import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.DiscoveredSensitiveContent;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.VisionModelPort;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import com.securedoc.platform.domain.vo.Confidence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Task 0083: a second, independent AI reading of the finished (redacted) file, with prompts of its own, for anything
 * sensitive that was never found. What it finds is never redacted by itself: the page goes to a person with the kinds
 * only. Values live in memory for this call; none is saved, logged or shown.
 *
 * <ul>
 *   <li>The text model reads every page's text; the vision model reads the image of a page with a redaction, of a page
 *       without text of its own and of a page read by OCR (with the entity's vision switch on).</li>
 *   <li>What points at a cover, at digits that are kept on purpose, or at what a person decided to keep is no hit.</li>
 *   <li>A page whose answer can't be used goes to a person. A model that can't be asked stops the document.</li>
 * </ul>
 */
public final class SecondCheck {
    private static final Logger log = LoggerFactory.getLogger(SecondCheck.class);

    /** The detector name of a page the second check sends to a person; its version holds the kinds. */
    public static final String SOURCE = "second-check";
    /** Short names for the kinds: a finding stores them in 50 characters. Never rename one. */
    private static final Map<Kind, String> CODES = codes();
    private static final String UNREAD = "UNREAD";

    /** At least this share of a box is black: the model pointed at a cover. */
    private static final double COVERED = 0.35;
    private static final int BLACK = 12;
    private static final int LITTLE_TEXT = 20;
    private static final int BIRTH_LABEL_DISTANCE = 80;
    private static final double SAME_PLACE = 0.3;
    private static final int MAX_PAGES_NAMED = 20;
    private static final Pattern BIRTH = Pattern.compile("birth|d.?o.?b|born", Pattern.CASE_INSENSITIVE);
    private static final Pattern RANGE = Pattern.compile("\\b\\d{3}\\s*(?:-|\\x{2013}|to)\\s*\\d{3}\\b");
    private static final Pattern SCORE = Pattern.compile("(?<![\\d.,-])[3-8]\\d\\d(?![\\d.,-])");
    private static final Pattern ONE_SCORE = Pattern.compile("\\D*[3-8]\\d\\d\\D*");

    private final TextExtractionPort extraction;
    private final SensitiveContentAnalysisPort textModel;
    private final PageImagePort images;
    private final VisionModelPort visionModel;

    /**
     * Task 0338 (owner 12 Dec 11:25, test runs only): true while the vision model must not read the finished file, to
     * measure the first check alone. Wired from {@code securedoc.test.final-check-vision.enabled=false} and only under a
     * licence for tests; never false in a product's default. Everything else of the check runs as before.
     */
    private java.util.function.BooleanSupplier visionOffForTests = () -> false;

    /** Task 0338: the vision model reads nothing of the finished file while {@code off} says so (tests only). */
    public SecondCheck withVisionOffForTests(java.util.function.BooleanSupplier off) {
        this.visionOffForTests = Objects.requireNonNull(off);
        return this;
    }


    public SecondCheck(TextExtractionPort extraction, SensitiveContentAnalysisPort textModel, PageImagePort images,
                       VisionModelPort visionModel) {
        this.extraction = Objects.requireNonNull(extraction);
        this.textModel = Objects.requireNonNull(textModel);
        this.images = Objects.requireNonNull(images);
        this.visionModel = Objects.requireNonNull(visionModel);
    }

    /**
     * Task 0165 (0160 F46, owner 0147 "on any path"): the case's own field values (normalized, as
     * {@code CaseOwnValues.normalized}); an ID-like item over one of them is the case's own number. Null: not wired.
     */
    private java.util.function.BiFunction<TenantId, DocumentId, Set<String>> ownValues;

    public SecondCheck withOwnCaseValues(java.util.function.BiFunction<TenantId, DocumentId, Set<String>> values) {
        this.ownValues = Objects.requireNonNull(values);
        return this;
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

    /** Opens the finished file. */
    @FunctionalInterface
    public interface Finished {
        InputStream open() throws IOException;
    }

    /** @param pagesToCheck one per page, unlocated, with its kinds; never a value */
    public record Result(int pagesChecked, int pagesSkipped, List<Finding> pagesToCheck, Set<AiModel> models) {
        public String auditDetail() {
            return "Second check: pages=" + pagesChecked + ", checkedByAPersonBefore=" + pagesSkipped
                    + ", pagesToCheck=" + pagesToCheck.size()
                    + (pagesToCheck.isEmpty() ? "" : ", found=[" + found() + "]")
                    + (models.isEmpty() ? "" : ", aiModels=[" + FindingOrigin.encodeModels(models) + "]");
        }

        private String found() {
            return pagesToCheck.stream().limit(MAX_PAGES_NAMED).map(f -> "p" + f.location().pageNumber() + ":"
                    + String.join("+", kindsOf(f))).collect(Collectors.joining(" "));
        }
    }

    /**
     * The kinds a page was sent to a person for; null when the second check did not send it. A page whose answer could
     * not be used says UNREAD.
     */
    public static List<String> kindsOf(Finding finding) {
        if (finding.entityType() != EntityType.UNREAD_PAGE || finding.detectorSource() == null
                || !SOURCE.equals(finding.detectorSource().detectorName())) return null;
        return List.of(finding.detectorSource().version().split(","));
    }

    /**
     * @param dismissed    what a person decided to keep visible, and the pages a person checked
     * @param keptByPerson the text of those that have one; in memory only
     */
    public Result run(TenantId tenantId, DocumentId documentId, TenantRedactionPolicy policy, Finished finished,
                      List<RedactionTarget> targets, List<Finding> dismissed, List<String> keptByPerson) {
        Set<Integer> checkedByAPerson = dismissed.stream()
                .filter(f -> f.entityType() == EntityType.UNREAD_PAGE && !f.location().hasBoundingBox()
                        && !NotPlacedPageCheck.is(f))
                .map(f -> f.location().pageNumber()).collect(Collectors.toSet());
        return run(tenantId, documentId, policy, finished, targets, dismissed, keptByPerson, checkedByAPerson, null);
    }

    /**
     * Task 0119: the pages a person finished in this case are not read again; {@code readings} are the vision readings
     * of this file shared with the final check (null: none shared), so a picture page is read once.
     */
    public Result run(TenantId tenantId, DocumentId documentId, TenantRedactionPolicy policy, Finished finished,
                      List<RedactionTarget> targets, List<Finding> dismissed, List<String> keptByPerson,
                      Set<Integer> checkedByAPerson, Map<Integer, VisionPageResult> readings) {
        long started = System.nanoTime();
        List<TextExtractionPort.PageText> pages;
        int finishedByAPerson = 0;
        try (InputStream in = finished.open()) {
            if (checkedByAPerson.isEmpty()) {
                // Task 0209: our own finished file: its layer over a redacted picture is our own reading.
                pages = extraction.extractFinished(in, "application/pdf", null).pages();
            } else {
                // Task 0119: no OCR of the pages a person finished.
                Set<Integer> notChecked = new java.util.TreeSet<>();
                for (TextExtractionPort.PageText page : extraction.extractTextLayer(in, "application/pdf").pages()) {
                    if (checkedByAPerson.contains(page.pageNumber())) finishedByAPerson++;
                    else notChecked.add(page.pageNumber());
                }
                if (notChecked.isEmpty()) {
                    pages = List.of();
                } else {
                    try (InputStream again = finished.open()) {
                        pages = extraction.extractFinished(again, "application/pdf", notChecked).pages();
                    }
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("The finished file could not be read for the second check");
        }
        VisionModelPort visionModel = sharing(this.visionModel, readings);
        Set<String> kept = keptByPerson.stream().map(RedactedValues::comparable)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<Integer> redacted = targets.stream().map(RedactionTarget::pageNumber).collect(Collectors.toSet());

        Set<AiModel> models = new LinkedHashSet<>();
        Set<String> own = ownValuesOf(tenantId, documentId);
        Map<Integer, Set<String>> hits = new TreeMap<>();
        int checked = 0;
        int skipped = finishedByAPerson;
        for (TextExtractionPort.PageText page : pages) {
            if (checkedByAPerson.contains(page.pageNumber())) {
                skipped++;
                continue;
            }
            checked++;
            Set<String> found = new LinkedHashSet<>(readText(tenantId, page, policy, targets, kept, models, own));
            boolean byImage = policy.vision().enabled() && !visionOffForTests.getAsBoolean()
                    && (redacted.contains(page.pageNumber())
                    || page.source() == TextExtractionPort.ExtractionSource.OCR
                    || page.text().strip().length() < LITTLE_TEXT);
            if (byImage) found.addAll(readImage(images, visionModel, page.pageNumber(), page.text(), policy, finished,
                    targets, dismissed, models));
            // Task 0225 (ii): a page whose "not placed" check a person dismissed is read again, but that same cause is
            // let stand there, so it never loops back for it.
            int number = page.pageNumber();
            if (dismissed.stream().anyMatch(f -> f.location().pageNumber() == number && NotPlacedPageCheck.is(f))) {
                found.remove(UNREAD);
            }
            if (!found.isEmpty()) hits.put(page.pageNumber(), found);
        }
        List<AiModel> tookPart = List.copyOf(models);
        List<Finding> toCheck = new ArrayList<>();
        hits.forEach((page, found) -> toCheck.add(Finding.create(tenantId, documentId, EntityType.UNREAD_PAGE,
                FindingLocation.unlocated(page), Confidence.of(0.0), new DetectorSource(SOURCE, inOrder(found)),
                FindingOrigin.of(DetectionPath.PAGE_CHECK, tookPart))));
        // Counts only.
        log.info("SECOND_CHECK_COMPLETED document={} pages={} skipped={} pagesToCheck={} durationMs={}", documentId,
                checked, skipped, toCheck.size(), (System.nanoTime() - started) / 1_000_000L);
        return new Result(checked, skipped, List.copyOf(toCheck), models);
    }

    /**
     * Task 0119: the model, asked once per page of one file: a page another check of the same file already read is
     * answered from {@code readings}, its items of the asked kinds only. Only a page that was read is kept. Null readings:
     * the model itself.
     */
    static VisionModelPort sharing(VisionModelPort model, Map<Integer, VisionPageResult> readings) {
        if (readings == null) return model;
        return (image, page, asked) -> {
            VisionPageResult had = readings.get(page);
            if (had != null) return had.onlyOf(asked);
            VisionPageResult result = model.read(image, page, asked);
            if (result.read()) readings.put(page, result);
            return result;
        };
    }

    private Set<String> readText(TenantId tenantId, TextExtractionPort.PageText page, TenantRedactionPolicy policy,
                                 List<RedactionTarget> targets, Set<String> kept, Set<AiModel> models,
                                 Set<String> own) {
        if (page.text().isBlank()) return Set.of();
        SensitiveContentAnalysisPort.AnalysisOutput output;
        try {
            output = textModel.analyze(new SensitiveContentAnalysisPort.AnalysisRequest(tenantId,
                    List.of(new SensitiveContentAnalysisPort.PageContent(page.pageNumber(), page.text())),
                    SensitiveContentAnalysisPort.AnalysisPolicy.ofSecondCheck()));
        } catch (TechnicalDependencyException failure) {
            // Task 0139: no AI set up is a page a person checks too.
            if (failure.failureCode() == TechnicalFailureCode.AI_INVALID_RESPONSE
                    || failure.failureCode() == TechnicalFailureCode.AI_NOT_CONFIGURED) return Set.of(UNREAD);
            throw failure;
        }
        models.addAll(output.models());
        Set<String> found = new LinkedHashSet<>();
        for (DiscoveredSensitiveContent item : output.findings()) {
            Kind kind = kind(item.entityType());
            EntityType type = CODES.containsKey(kind) ? VisionFindings.type(kind, policy.enabledEntityTypes()) : null;
            if (type == null) continue;
            // Task 0165 (F46): the case's own number is not a value left behind, as on the vision path.
            if (OWN_KINDS.contains(type) && !own.isEmpty() && item.matchedText() != null
                    && !CaseValuePlaces.in(item.matchedText(), own).isEmpty()) continue;
            String compared = RedactedValues.comparable(item.matchedText());
            boolean onPurpose = kept.contains(compared)
                    || targets.stream().anyMatch(t -> t.kept() != null && t.kept().are(compared));
            if (!onPurpose && plausible(kind, item.matchedText(), page.text())) found.add(CODES.get(kind));
        }
        return found;
    }


    /** The short name a page of the final check gets when the vision model's answer can't be used. */
    static final String UNREAD_CODE = UNREAD;

    /**
     * Task 0103: also the final check's reading of a page that was a picture in the original (the owner's run 2: OCR
     * misread two handwritten dates, so the pattern search of the finished file could not see them either). The model's
     * findings on the finished page image, less what points at a cover, at digits kept on purpose or at what a person
     * kept. A model that can't be asked throws, as in the second check.
     */
    static Set<String> readImage(PageImagePort images, VisionModelPort visionModel, int number, String text,
                                 TenantRedactionPolicy policy, Finished finished, List<RedactionTarget> targets,
                                 List<Finding> dismissed, Set<AiModel> models) {
        return readImage(images, visionModel, number, text, null, policy, finished, targets, dismissed, models);
    }

    /**
     * Task 0131 (item 7, the final check): with the finished page's words, an item whose box clearly holds no value of
     * its kind, or a masked one, is no hit, as in detection (task 0165: {@link VisionFindings#decideModelBox}).
     */
    static Set<String> readImage(PageImagePort images, VisionModelPort visionModel, int number, String text,
                                 com.securedoc.platform.application.port.out.TextExtractionPort.PageText words,
                                 TenantRedactionPolicy policy, Finished finished, List<RedactionTarget> targets,
                                 List<Finding> dismissed, Set<AiModel> models) {
        return readImage(images, visionModel, number, text, words, policy, finished, targets, dismissed, models, Set.of());
    }

    /**
     * Task 0147 (owner, D14 to D16), the final check: a bank number needs bank words on the page (a check line's items
     * are bank context themselves), and an ID-like item whose box holds the case's own value (matched loosely) is no
     * hit.
     */
    static Set<String> readImage(PageImagePort images, VisionModelPort visionModel, int number, String text,
                                 com.securedoc.platform.application.port.out.TextExtractionPort.PageText words,
                                 TenantRedactionPolicy policy, Finished finished, List<RedactionTarget> targets,
                                 List<Finding> dismissed, Set<AiModel> models, Set<String> ownValues) {
        return readItems(images, visionModel, number, text, words, policy, finished, targets, dismissed, models, ownValues)
                .stream().map(Seen::code).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * Task 0165: what the model still sees, one per item. {@code type} and {@code box} null: the page could not be read
     * ({@link #UNREAD_CODE}). {@code reason}: with the page's words, the own-label rule's reason a person decides
     * ({@link com.securedoc.platform.domain.finding.FindingPlacement#LEFT_READABLE} for a value the rule covers); null
     * without them.
     */
    /** Task 0210: why a page is checked by a person (codes only, never a value). See {@link Seen#unread(String)}. */
    static final String NOT_RENDERED = "NOT_RENDERED";
    static final String ANSWER_NOT_USABLE = "ANSWER_NOT_USABLE";
    static final String MODEL_NOT_SET = "MODEL_NOT_SET";
    static final String MODEL_NOT_ASKED = "MODEL_NOT_ASKED";
    static final String CHECK_LINES_NOT_SEARCHED = "CHECK_LINES_NOT_SEARCHED";
    static final String ITEMS_NOT_PLACED = "ITEMS_NOT_PLACED";
    static final String IMAGE_NOT_DECODED = "IMAGE_NOT_DECODED";

    record Seen(String code, EntityType type, BoundingBox box, String reason, String labelWords) {
        /**
         * Task 0210 (design chat 14:10): a page the model's reading can't vouch for, with its cause (one of the
         * {@code PAGE_*} codes): every page check names why it holds. It holds exactly as before.
         */
        static Seen unread(String cause) {
            return new Seen(UNREAD, null, null, java.util.Objects.requireNonNull(cause), null);
        }

        /**
         * Task 0196: the model's answer looped or stopped part-way (READ_IN_PART): one page check for a person, never
         * cleared by asking the page again.
         */
        static Seen readInPart() {
            return new Seen(UNREAD, null, null, VisionPageResult.READ_IN_PART, null);
        }
    }

    /**
     * Task 0165 (E5, D9): with the finished page's words, each item is decided by the own-label rule as in detection
     * ({@link VisionFindings#decideModelBox}): no value there is no hit (replaces task 0131's {@code holdsNoValue}).
     */
    /**
     * Task 0181 (A, QUEUE-C 11:34): the final check's own vision items, as the debug trace's
     * {@code finalCheck.vision.decided} (the phase names it), so a page replay can give the check its own answer back.
     */
    private static void traceItems(int number, VisionPageResult result) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (VisionPageResult.Item item : result.items()) {
            var b = item.box();
            items.add(DebugTrace.data("kind", item.kind().name(),
                    "checkLine", item.checkLine(), "box", b == null ? null : List.of(b.left(), b.top(), b.width(), b.height()),
                    "text", item.text(), "labelWords", item.labelWords()));
        }
        DebugTrace.record(number, "vision.decided",
                DebugTrace.data("read", result.read(), "code", result.code(),
                        "reason", result.reason(), "incomplete", result.incomplete(), "items", items));
    }

    static List<Seen> readItems(PageImagePort images, VisionModelPort visionModel, int number, String text,
                                com.securedoc.platform.application.port.out.TextExtractionPort.PageText words,
                                TenantRedactionPolicy policy, Finished finished, List<RedactionTarget> targets,
                                List<Finding> dismissed, Set<AiModel> models, Set<String> ownValues) {
        return readItems(images, visionModel, number, text, words, null, policy, finished, targets, dismissed, models,
                ownValues);
    }

    /**
     * Task 0228 (2) (design chat 5 Dec 15:45): with {@code otherWords}, the finished page's words as the platform's
     * other reading gives them (the Python reading, when that is the platform's). An item whose own characters stand
     * nowhere on {@code words} but do on {@code otherWords} is placed and decided on those words instead, as on
     * {@code words}; an item on neither is "not placed" as before. Null: {@code words} alone, as before.
     */
    static List<Seen> readItems(PageImagePort images, VisionModelPort visionModel, int number, String text,
                                com.securedoc.platform.application.port.out.TextExtractionPort.PageText words,
                                com.securedoc.platform.application.port.out.TextExtractionPort.PageText otherWords,
                                TenantRedactionPolicy policy, Finished finished, List<RedactionTarget> targets,
                                List<Finding> dismissed, Set<AiModel> models, Set<String> ownValues) {
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneOffset.UTC);
        PageImagePort.PageImage image;
        try (InputStream in = finished.open()) {
            image = images.render(in, number, VisionModelPort.IMAGE_LONG_SIDE);
        } catch (IOException | RuntimeException notRendered) {
            if (Thread.currentThread().isInterrupted()) {
                throw new IllegalStateException("The second check was interrupted");
            }
            return List.of(Seen.unread(NOT_RENDERED));
        }
        VisionPageResult result = com.securedoc.platform.application.vision.VisionPageReader.onPage(
                visionModel.read(image, number, VisionKinds.asked(policy.enabledEntityTypes())), image);
        if (DebugTrace.on()) traceItems(number, result);
        if (!result.read()) {
            // Task 0139: no vision model set up is a page a person checks too, like an unusable answer.
            if (LvErrorCode.AI_005.code().equals(result.code())) return List.of(Seen.unread(ANSWER_NOT_USABLE));
            if ("AI_NOT_CONFIGURED".equals(result.reason())) return List.of(Seen.unread(MODEL_NOT_SET));
            throw new TechnicalDependencyException(TechnicalDependency.AI, failure(result.code()), false,
                    "The second check's vision model could not be asked");
        }
        models.add(result.model());
        // Task 0092: a check's line that is still to be seen, whatever the model says.
        List<VisionPageResult.Item> items = new ArrayList<>(result.items());
        try (InputStream in = finished.open()) {
            for (PageImagePort.CheckLine line : images.checkLines(in, number)) {
                items.add(new VisionPageResult.Item(Kind.ROUTING_NUMBER, line.routing(), true));
                items.add(new VisionPageResult.Item(Kind.BANK_ACCOUNT, line.account(), true));
            }
        } catch (IOException | RuntimeException notSearched) {
            if (Thread.currentThread().isInterrupted()) {
                throw new IllegalStateException("The second check was interrupted");
            }
            return List.of(Seen.unread(CHECK_LINES_NOT_SEARCHED));
        }
        List<Seen> found = new ArrayList<>();
        boolean looped = result.incomplete() && VisionPageResult.READ_IN_PART.equals(result.reason());
        List<BoundingBox> covers = covers(targets, number);
        if (DebugTrace.on()) {
            // Task 0210: the full covers of the checked page (places only), so a replay shows what a box stood beside.
            DebugTrace.record(number, "vision.covers", DebugTrace.data("boxes", covers.stream()
                    .map(c -> List.of(c.left(), c.top(), c.width(), c.height())).toList()));
        }
        // Task 0249 (design chat P-C1, 6 Dec 04:42; v6-18): an answer that looped only on placeholders, each on its own
        // cover (half the cover's area or more, and 0242's five guards with 0246's placeholder rule), every other item on
        // a cover, the next asking complete: the page is read in full. The loop's allowance for items without characters
        // (onlyTheLoop) goes with it; each item is still decided below.
        boolean loopOnOwnCovers = looped && loopedOnOwnCovers(result.looped(), result.items(), words, policy, targets,
                number);
        if (loopOnOwnCovers) {
            looped = false;
            if (DebugTrace.on()) {
                DebugTrace.record(number, "vision.loopOnOwnCovers", DebugTrace.data("items", result.looped().size()));
            }
        }
        if (result.incomplete() && !loopOnOwnCovers) {
            found.add(VisionPageResult.READ_IN_PART.equals(result.reason()) ? Seen.readInPart()
                    : Seen.unread(ITEMS_NOT_PLACED));
        }
        BufferedImage pixels = null;
        boolean notPlacedHeld = false;
        boolean passportOff = !policy.enabledEntityTypes().contains(EntityType.PASSPORT_NUMBER);
        for (VisionPageResult.Item given : items) {
            // Task 0228 (2): the item's characters nowhere on the standard reading's words but on the other reading's:
            // placed and decided on those. A failed other reading is the standard one again (its fallback): no change.
            com.securedoc.platform.application.port.out.TextExtractionPort.PageText onWords = words;
            String onText = text;
            // Task 0240: an MRZ row's start counts as found there (nowhereOn).
            if (otherWords != null && words != null && nowhereOn(given, words, passportOff)
                    && !nowhereOn(given, otherWords, passportOff)) {
                onWords = otherWords;
                onText = otherWords.text();
            }
            boolean nowhere = false;
            placed: {
                // Task 0196: a box beside the model's own characters on the finished page is moved onto them, as in
                // detection; a covered value has no words, so a box only moves onto characters still readable.
                VisionPageResult.Item item = onWords == null ? given
                        : given.withBox(VisionFindings.placedOnValue(given, given.box(), onWords));
                EntityType type = CODES.containsKey(item.kind())
                        ? VisionFindings.type(item.kind(), policy.enabledEntityTypes()) : null;
                // Task 0240 (P1, design chat 6 Dec 04:42; v6e-30): an ID item the model and the page both label a
                // passport only, with a passport's shape and no licence word on its rows, is a passport number, not the
                // licence that stands in for it (off: no finding, no hold).
                if (type != null && onWords != null && VisionFindings.passportByLabel(item, item.box(), onWords)) {
                    type = policy.enabledEntityTypes().contains(EntityType.PASSPORT_NUMBER) ? EntityType.PASSPORT_NUMBER
                            : null;
                    if (DebugTrace.on()) {
                        DebugTrace.record(number, "vision.passportByLabel",
                                DebugTrace.data("kind", type == null ? "off" : type.name()));
                    }
                }
                if (type == null || (item.kind() == Kind.CREDIT_SCORE && !scoreIn(onText))) break placed;
                // Task 0261 (P11; v6e-05's passport): with passport numbers off, the second MRZ row's part after the date
                // of birth (check digit, sex, expiry, check digit), reported as an ID, is no value: no hold.
                if (passportOff && item.kind() == Kind.GOVERNMENT_ID && onWords != null
                        && VisionFindings.mrzSecondRowTail(item, onWords)) {
                    if (DebugTrace.on()) DebugTrace.record(number, "vision.mrzRowTail", DebugTrace.data("kind", type.name()));
                    break placed;
                }
                // Task 0323 (owner's test 9 Dec, TS-530781; zone check on): an item on a confirmed machine-readable zone
                // whose characters are the zone's own other positions (expiry, nationality, check digits, fillers) is
                // explained by the zone: no value, no hold. One that differs from the zone, or reaches a value the zone
                // covers, is held as today.
                if (explainedByZone(item, targets, number)) {
                    if (DebugTrace.on()) {
                        DebugTrace.record(number, "vision.mrzZoneExplains", DebugTrace.data("kind", type.name()));
                    }
                    break placed;
                }
                // Task 0225 (design chat 11:05, 11:40; C's trusted-box proposal): the model's own characters (a value)
                // stand nowhere on the finished page's words and its box is on other readable words: the box is not
                // trusted, no rule-out at it may let the item go; the page is held.
                // (c) (design chat 12:20): a box on a cover is trusted only where the covered finding's own characters
                // (in memory, read from the original) share a run with the model's; on a cover of another value, or of
                // one without characters (a box a person drew, a value only the vision model read): held.
                OnCover onCover = onWords == null ? OnCover.NONE : onACover(given, item.box(), targets, number);
                if (onWords != null && nowhereOn(given, onWords, passportOff) && (onCover == OnCover.OTHER
                        || (onCover == OnCover.NONE && !VisionFindings.boxTrusted(given, item.box(), onWords, false)))) {
                    nowhere = true;
                    break placed;
                }
                if (keptDigits(targets, number, item.box()) || keptByAPerson(dismissed, number, type, item.box())) break placed;
                // Task 0197 (v6d passports): an item of another kind whose own characters are a passport's machine-readable
                // line is the MRZ reader's, as in detection (0193), also where the line's number is covered and OCR reads
                // the rest unsurely.
                // B's review and the design chat (03:22): only where the finished page's words in the box hold no digit
                // either; the page's words unknown or a readable number there: still held (the final check is the last net).
                if (type != EntityType.DATE_OF_BIRTH && type != EntityType.PASSPORT_NUMBER
                        && VisionFindings.mrzLine(item.text()) && onWords != null && !digitIn(onWords, item.box())) {
                    break placed;
                }
                // Task 0199 (design chat 04:24, LV-280 (2)): with passport numbers off, digits in the box that are only the
                // machine-readable line's passport-number field are a passport number (off), not another kind: no hold.
                // Any other readable digit in the box is still held.
                if (type != EntityType.DATE_OF_BIRTH && type != EntityType.PASSPORT_NUMBER
                        && !policy.enabledEntityTypes().contains(EntityType.PASSPORT_NUMBER)
                        && VisionFindings.onlyAPassportNumberField(onWords, item.box())) {
                    break placed;
                }
                // Task 0197 (v6d W-2s, URLA, passports): a box that holds a value already covered, and no readable digit
                // besides, is that covered value (the model boxed the row or the label with it). A readable value is held.
                if (onWords != null && onACoveredValue(type, item.box(), onWords, targets, number)) break placed;
                // Task 0242 (design chat 6 Dec 01:35; v6d-19, v6-16): the model's box for a value already covered, shifted
                // or taller than its cover: that covered value, not a hold (onItsOwnCover, five guards).
                if (onWords != null && onItsOwnCover(type, item, onWords, targets, number)) {
                    if (DebugTrace.on()) {
                        DebugTrace.record(number, "vision.onItsOwnCover", DebugTrace.data("kind", type.name()));
                    }
                    break placed;
                }
                // Task 0205 (R2, design chat 09:36): an item without characters on its own label (and a field number),
                // with a cover starting beside it and no readable digit on the row up to the next label: the label of the
                // covered value. Any other word or digit: held. The box is read as the box check reads it (with its margin).
                // Task 0260 (P3 (a), design chat 6 Dec 04:42; v6e-05's upgrade page): characters with no digit ("XXXX",
                // "redacted") are no value of their own, as 0246 reads a placeholder: R2 and R7 take them as none.
                if (onWords != null && withoutDigit(item.text()) && !item.checkLine()
                        && type != EntityType.FACE_PHOTO && type != EntityType.SIGNATURE
                        && OcrLabelBinding.onlyOwnLabelBesideACover(onWords, type, VisionFindings.widened(item.box()), covers)) {
                    break placed;
                }
                // Task 0212 (R7, design chat 14:57): an item without characters whose box (no digit in it) sits one row off
                // its own label, the label the model named, left-aligned, passing R2, with no readable digit on the box's row
                // from the label's left edge to the cover's right edge: that covered value's label too. Anything else: held.
                if (onWords != null && withoutDigit(item.text()) && !item.checkLine()
                        && type != EntityType.FACE_PHOTO && type != EntityType.SIGNATURE
                        && OcrLabelBinding.labelOneRowOff(onWords, type, VisionFindings.widened(item.box()), item.labelWords(),
                        covers)) {
                    break placed;
                }
                if (DebugTrace.on() && onWords != null && withoutDigit(item.text())) {
                    DebugTrace.record(number, "vision.notBesideCover", DebugTrace.data("kind", type.name(), "why",
                            OcrLabelBinding.whyNotBesideACover(onWords, type, VisionFindings.widened(item.box()), covers)));
                }
                if (maskedAccountLastFour(type, item, onWords)) break placed;
                if (cardWithoutACardShape(type, item, onWords)) {
                    if (DebugTrace.on()) {
                        DebugTrace.record(number, "vision.cardNoHit", DebugTrace.data("box", List.of(item.box().left(),
                                item.box().top(), item.box().width(), item.box().height())));
                    }
                    break placed;
                }
                if (idUnderAnotherNumbersLabel(item, onWords)) {
                    if (DebugTrace.on()) {
                        DebugTrace.record(number, "vision.idNoHit", DebugTrace.data("box", List.of(item.box().left(),
                                item.box().top(), item.box().width(), item.box().height())));
                    }
                    break placed;
                }
                VisionFindings.Decision decision = null;
                if (onWords != null) {
                    decision = VisionFindings.decideModelBox(type, item.box(), onWords, item.checkLine(), today,
                            policy.maskSsnLastFour(), item);
                    // Task 0225 (design chat 11:05, 12:20 (b)): a trusted box whose words decide no value, the model's own
                    // characters nowhere on the finished page's words: never let go, the page is held.
                    nowhere = decision == null && nowhereOn(given, onWords, passportOff)
                            && OcrLabelBinding.textIn(onWords, item.box()).text().chars().noneMatch(Character::isDigit);
                    if (decision == null) break placed;
                    // A date of birth held for a person, whose date the page's own label gives another meaning (a
                    // wire or debit date): not a date of birth, not held. Covered or without that label: as before.
                    if (decision.reason() != null
                            && VisionFindings.dateUnderAnotherDatesLabel(type, item.box(), onWords, today)) {
                        if (DebugTrace.on()) {
                            DebugTrace.record(number, "vision.otherDate", DebugTrace.data("kind", type.name()));
                        }
                        break placed;
                    }
                }
                if (onlyTheLoop(looped, item, decision)) break placed;
                if (BankContext.bankKind(type) && !item.checkLine() && onText != null && !BankContext.present(onText)) break placed;
                if (onWords != null && !ownValues.isEmpty() && OWN_KINDS.contains(type) && !CaseValuePlaces.in(
                        OcrLabelBinding.textIn(onWords, item.box()).text(), ownValues).isEmpty()) break placed;
                if (pixels == null) pixels = decode(image);
                if (pixels == null) return List.of(Seen.unread(IMAGE_NOT_DECODED));
                if (black(pixels, item.box()) >= COVERED) break placed;
                String reason = null;
                if (decision != null) {
                    // A kind the entity turned off is never covered as the kind it can't be told from (task 0163, bug 3).
                    reason = VisionFindings.stoodIn(item.kind(), type) ? com.securedoc.platform.domain.finding
                            .FindingPlacement.KIND_UNSURE : decision.reason() == null ? com.securedoc.platform.domain
                            .finding.FindingPlacement.LEFT_READABLE : decision.reason();
                }
                found.add(new Seen(CODES.get(item.kind()), type, heldBox(item, type, onWords, number), reason,
                        decision == null ? null : decision.labelWords()));
            }
            if (nowhere && !notPlacedHeld) {
                found.add(Seen.unread(ITEMS_NOT_PLACED));
                notPlacedHeld = true;
            }
        }
        return found;
    }

    /** Task 0225 (c): where a vision item's box stands against the page's full covers. */
    /** Task 0242: this share of a cover's area inside the box (or of its height, in the box's row band) is "on it". */
    static final double OWN_COVER_SHARE = 0.25;
    static final double OWN_COVER_ROW_SHARE = 0.5;

    /**
     * Task 0242 (design chat 6 Dec 01:35, A's cause 6; v6d-19, v6-16): a vision item that re-reports a value the final
     * check's own file already covers, its box shifted or taller than the cover, so 0197's {@link #onACoveredValue}
     * (half the cover inside, no readable digit) did not take it and it was held CHARACTERS_UNSURE. True only when all
     * five hold:
     * <ol>
     *   <li>a full cover of a finding of the item's kind overlaps the box: at least {@link #OWN_COVER_SHARE} of its area
     *       inside, or the box's row band over at least {@link #OWN_COVER_ROW_SHARE} of its height (and across it);</li>
     *   <li>the model's label words are that kind's own label ({@link OcrLabelBinding#namesOwnLabel});</li>
     *   <li>the finished page's words in the box hold no digit but ID card field codes ("1 RADCLIFFE");</li>
     *   <li>the model's characters are that cover's value ({@link VisionFindings#sameValueAs}: a real digit, look-alikes
     *       folded);</li>
     *   <li>those characters stand nowhere readable on the finished page ({@link VisionFindings#ownCharactersNowhere}).</li>
     * </ol>
     * Task 0246 (P2, design chat 6 Dec 03:38): characters without a digit (a placeholder, or none) pass guard 4, and
     * guard 5 is run with the covered finding's own value: it stands nowhere readable on the finished page.
     * Anything else: false, and the item goes on as before (held where it was held).
     */
    /**
     * Task 0225's "nowhere" for the final check. Task 0240 (P1, design chat 6 Dec 04:42; v6e-30): with passport numbers
     * off, characters that are the start of a passport's second machine-readable row (its number field and country) stand
     * inside the row OCR reads as one word: found, not nowhere; where the box lies decides as before (0199).
     * Task 0252 (P4; v6e-20): a credit-score item whose characters hold no possible score is never "nowhere".
     * Task 0253 (P-C3; v6d-23): only here. Every other decision keeps the model's characters, so 0195's "no score in the
     * box's words nor in the model's characters" still lets "FICO 8" in a Model column go, as before 0252.
     */
    /** Task 0260 (P3 (a)): the model's characters hold no digit (none, "XXXX", "redacted"). */
    static boolean withoutDigit(String text) {
        return text == null || text.chars().noneMatch(c -> c >= '0' && c <= '9');
    }

    static boolean nowhereOn(VisionPageResult.Item given, TextExtractionPort.PageText words, boolean passportOff) {
        if (withoutScorelessCharacters(given) != given) return false;
        if (!VisionFindings.ownCharactersNowhere(given, words)) return false;
        if (passportOff && VisionFindings.mrzSecondLineStartOn(given, words)) return false;
        // Task 0255 (P8, design chat 6 Dec 07:40; v6e-05's passport): an ID item whose characters start one word of the
        // passport's second machine-readable row is found there too.
        return !(passportOff && given.kind() == Kind.GOVERNMENT_ID
                && VisionFindings.mrzSecondRowWordStartOn(given, words));
    }

    static boolean onItsOwnCover(EntityType type, VisionPageResult.Item item, TextExtractionPort.PageText words,
                                 List<RedactionTarget> targets, int page) {
        if (item.box() == null || type == EntityType.FACE_PHOTO || type == EntityType.SIGNATURE) return false;
        // Task 0254 (P6, design chat 6 Dec 07:40; v6-16's second applicant, 23 % of the cover in the model's box, 46 %
        // with the margin): guards 1 and 3 read the box as the final check's box reads do, with its margin
        // (VisionFindings.widened); guard 3 can only hold more there.
        BoundingBox box = VisionFindings.widened(item.box());
        if (!OcrLabelBinding.namesOwnLabel(type, item.labelWords())) return false;
        // Task 0254 (P7; v6d-19): the kind's own label glued to a field code ("3D0B") is a label, not a value's digit.
        if (OcrLabelBinding.digitBesideFieldCodesIn(words, box, type)) return false;
        // Task 0246 (P2, design chat 6 Dec 03:38): the model mostly writes a placeholder for a value it sees covered
        // ("XXXX-XX-XX", "redacted", nothing). Characters without a digit are no value: guard 4 passes, and guard 5 is run
        // with the covered finding's own value (below); guards 1-3 still hold.
        boolean placeholder = item.text() == null || item.text().chars().noneMatch(c -> c >= '0' && c <= '9');
        if (!placeholder && !VisionFindings.ownCharactersNowhere(item, words)) return false;
        for (RedactionTarget t : targets) {
            if (t.pageNumber() != page || t.kept() != null || t.width() <= 0 || t.height() <= 0) continue;
            if (t.covered() == null || t.covered().kind() != type) continue;
            double w = Math.min(t.left() + t.width(), box.left() + box.width()) - Math.max(t.left(), box.left());
            double h = Math.min(t.top() + t.height(), box.top() + box.height()) - Math.max(t.top(), box.top());
            // T37: a turned cover is asked by its own shape, and the row allowance (made for upright boxes) is not used.
            double inside = t.areaWithin(box.left(), box.top(), box.width(), box.height());
            if (w <= 0 || h <= 0 || inside <= 0) continue;
            boolean on = inside >= OWN_COVER_SHARE * t.area()
                    || (!t.isTurned() && h >= OWN_COVER_ROW_SHARE * t.height());
            if (!on) continue;
            if (placeholder ? coveredValueNowhere(item, t.covered().toCompare(), words)
                    : VisionFindings.sameValueAs(item.text(), t.covered().toCompare())) {
                return true;
            }
        }
        return false;
    }

    private static final Pattern THREE_DIGITS = Pattern.compile("\\d{3}");

    /**
     * Task 0252 (P4, design chat 6 Dec 05:42; v6e-20 credit-auth): the final check's model gave "Model FICO 8" as a
     * covered score's characters; OCR reads "Model" and "FICO 8" on two rows, so they stood "nowhere" and the page was
     * held ITEMS_NOT_PLACED. A credit-score item whose characters hold no run of three digits holds no score: for the
     * "nowhere" test only ({@link #nowhereOn}, task 0253), it is taken as an item without characters. Any other kind, or
     * characters with a three-digit run: unchanged.
     */
    static VisionPageResult.Item withoutScorelessCharacters(VisionPageResult.Item item) {
        if (item.kind() != Kind.CREDIT_SCORE || item.text() == null || THREE_DIGITS.matcher(item.text()).find()) return item;
        return new VisionPageResult.Item(item.kind(), item.box(), item.checkLine(), null, item.labelWords());
    }

    /** Task 0249 (design chat 6 Dec 04:42): a looped item's box over at least this share of its cover's area. */
    static final double LOOPED_COVER_SHARE = 0.5;

    /**
     * Task 0249 (design chat P-C1, 6 Dec 04:42): every item the answer looped on is a placeholder (characters given, no
     * digit anywhere) whose box lies over at least {@link #LOOPED_COVER_SHARE} of a full cover of its own kind and that is
     * on its own cover by {@link #onItsOwnCover} (the finished page's words known, the kind switched on); and every other
     * item of the answer (the second asking's included) overlaps a full cover. None looped, or any one not: false (the
     * page stays read in part and goes to a person).
     */
    static boolean loopedOnOwnCovers(List<VisionPageResult.Item> looped, List<VisionPageResult.Item> items,
                                     TextExtractionPort.PageText words, TenantRedactionPolicy policy,
                                     List<RedactionTarget> targets, int page) {
        if (looped.isEmpty() || words == null) return false;
        for (VisionPageResult.Item item : looped) {
            if (item.text() == null || item.text().chars().anyMatch(Character::isDigit)) return false;
            EntityType type = CODES.containsKey(item.kind())
                    ? VisionFindings.type(item.kind(), policy.enabledEntityTypes()) : null;
            if (type == null || !overHalfOfItsCover(type, item.box(), targets, page)
                    || !onItsOwnCover(type, item, words, targets, page)) {
                return false;
            }
        }
        for (VisionPageResult.Item item : items) {
            if (!onAnyCover(item.box(), targets, page)) return false;
        }
        return true;
    }

    /** Task 0249: the box lies over at least half the area of a full cover of {@code type} on the page. */
    private static boolean overHalfOfItsCover(EntityType type, BoundingBox box, List<RedactionTarget> targets, int page) {
        for (RedactionTarget t : targets) {
            if (t.pageNumber() != page || t.kept() != null || t.width() <= 0 || t.height() <= 0) continue;
            if (t.covered() == null || t.covered().kind() != type) continue;
            // T37: the cover's own shape (a turned cover's, never its upright box).
            double inside = t.areaWithin(box.left(), box.top(), box.width(), box.height());
            if (inside > 0 && inside >= LOOPED_COVER_SHARE * t.area()) return true;
        }
        return false;
    }

    /** Task 0249: the box overlaps a full cover on the page. */
    private static boolean onAnyCover(BoundingBox box, List<RedactionTarget> targets, int page) {
        for (RedactionTarget t : targets) {
            if (t.pageNumber() != page || t.kept() != null || t.width() <= 0 || t.height() <= 0) continue;
            // T37: overlaps the cover's own shape.
            if (t.areaWithin(box.left(), box.top(), box.width(), box.height()) > 0) {
                return true;
            }
        }
        return false;
    }

    /** Task 0246: guard 5 for a placeholder: the covered value's own characters stand nowhere on the finished page. */
    private static boolean coveredValueNowhere(VisionPageResult.Item item, String covered, TextExtractionPort.PageText words) {
        if (covered == null || covered.isBlank()) return false;
        return VisionFindings.ownCharactersNowhere(new VisionPageResult.Item(item.kind(), item.box(), false, covered,
                item.labelWords()), words);
    }

    private enum OnCover { NONE, SAME_VALUE, OTHER }

    /** Task 0323: an item's characters this many or more (fillers run together) before the zone explains it. */
    static final int ZONE_EXPLAINS_MIN = 5;

    /**
     * Task 0323 (owner's test 9 Dec, TS-530781): the item stands on a confirmed machine-readable zone and its characters
     * are the zone's own: its box's middle lies within the zone's covers' rows (one row's height above and below them,
     * where the zone's other lines stand), and its characters (spaces out, "«" as "&lt;", runs of fillers as one, at least
     * {@link #ZONE_EXPLAINS_MIN}) are a run of one of the zone's known lines that holds none of the values the zone
     * covers ({@code MrzZone.knownLines}). Any other character, a character of a covered value, or no confirmed zone
     * on the page (the zone check off): false, held as today.
     */
    static boolean explainedByZone(VisionPageResult.Item item, List<RedactionTarget> targets, int page) {
        if (item.box() == null || item.text() == null) return false;
        String read = item.text().replaceAll("\\s", "").replace('\u00AB', '<');
        if (!read.matches("[A-Z0-9<]+")) return false;
        read = read.replaceAll("<+", "<");
        if (read.length() < ZONE_EXPLAINS_MIN) return false;
        double top = Double.MAX_VALUE;
        double bottom = -Double.MAX_VALUE;
        double row = 0;
        List<String> lines = new ArrayList<>();
        for (RedactionTarget t : targets) {
            if (t.pageNumber() != page || t.covered() == null || t.covered().zoneLines().isEmpty()) continue;
            top = Math.min(top, t.top());
            bottom = Math.max(bottom, t.top() + t.height());
            row = Math.max(row, t.height());
            for (String line : t.covered().zoneLines()) if (!lines.contains(line)) lines.add(line);
        }
        if (lines.isEmpty()) return false;
        double middle = item.box().top() + item.box().height() / 2;
        if (middle < top - row || middle > bottom + row) return false;
        for (String line : lines) {
            if (line.replaceAll("<+", "<").contains(read)) return true;
        }
        return false;
    }

    /**
     * Task 0225 (c): the box overlaps no full cover (NONE); one of the covers it overlaps covers the model's own value,
     * their characters sharing a run (SAME_VALUE); or it overlaps only covers of other values or of values without
     * characters (OTHER).
     */
    private static OnCover onACover(VisionPageResult.Item item, BoundingBox box, List<RedactionTarget> targets,
                                    int page) {
        OnCover on = OnCover.NONE;
        for (RedactionTarget t : targets) {
            if (t.pageNumber() != page || t.kept() != null || t.width() <= 0 || t.height() <= 0) continue;
            // T37: overlaps the cover's own shape (a turned cover's, never its upright box).
            if (!(t.areaWithin(box.left(), box.top(), box.width(), box.height()) > 0)) continue;
            if (t.covered() != null && VisionFindings.sharesARunWith(item.text(), t.covered().toCompare())) {
                return OnCover.SAME_VALUE;
            }
            on = OnCover.OTHER;
        }
        return on;
    }

    /** Task 0147: the kinds a case's own number can be taken for (as in detection). */
    private static final Set<EntityType> OWN_KINDS = java.util.EnumSet.of(EntityType.BANK_ACCOUNT_NUMBER,
            EntityType.BANK_ROUTING_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER, EntityType.SSN,
            EntityType.ITIN, EntityType.NATIONAL_ID_NUMBER); // ITIN: task 0165, as in detection since task 0163 (audit bug 4)

    // ------------------------------------------------------------------------------------------------ what counts

    /** The shape of its kind; a date of birth also has a birth label close before it. */
    static boolean plausible(Kind kind, String value, String page) {
        long digits = value.chars().filter(c -> c >= '0' && c <= '9').count();
        return switch (kind) {
            case SSN, ROUTING_NUMBER -> digits == 9;
            case DATE_OF_BIRTH -> digits >= 5 && born(value, page);
            case CREDIT_CARD_NUMBER -> digits >= 13 && digits <= 19;
            case CREDIT_SCORE -> ONE_SCORE.matcher(value).matches();
            case BANK_ACCOUNT -> digits >= 4 && digits <= 17;
            case GOVERNMENT_ID -> digits >= 5;
            case CVV -> digits == 3 || digits == 4; // task 0217: asked since second-check-vision-v3
            case SIGNATURE, FACE_PHOTO -> false;
        };
    }

    /** At any place the value stands, not only the first. */
    private static boolean born(String value, String page) {
        for (int at = page.indexOf(value); at >= 0; at = page.indexOf(value, at + 1)) {
            if (BIRTH.matcher(page.substring(Math.max(0, at - BIRTH_LABEL_DISTANCE), at)).find()) return true;
        }
        return false;
    }

    /** A range such as 300-850 is not a score; with too little text to tell, the model is believed. */
    static boolean scoreIn(String text) {
        if (text.strip().length() < LITTLE_TEXT) return true;
        return text.toLowerCase(Locale.ROOT).contains("score")
                && SCORE.matcher(RANGE.matcher(text).replaceAll(" ")).find();
    }

    private static boolean keptDigits(List<RedactionTarget> targets, int page, BoundingBox box) {
        RedactionTarget hit = RedactionTarget.of(page, box.left(), box.top(), box.width(), box.height());
        return targets.stream().anyMatch(t -> t.kept() != null && t.intersects(hit));
    }

    /** Task 0197: this share of a full cover inside a box makes the cover that box's value. */
    static final double COVER_INSIDE = 0.5;

    /** Task 0197: a digit in the finished page's words inside the box. */
    private static boolean digitIn(TextExtractionPort.PageText words, BoundingBox box) {
        return OcrLabelBinding.textIn(words, box).text().chars().anyMatch(Character::isDigit);
    }

    /**
     * Task 0197: the box holds at least {@link #COVER_INSIDE} of a cover that removes a value in full, and the finished
     * page's words in the box hold no digit: what the model sees there is the covered value. Never for a picture kind.
     */
    static boolean onACoveredValue(EntityType type, BoundingBox box, TextExtractionPort.PageText words,
                                   List<RedactionTarget> targets, int page) {
        if (type == EntityType.FACE_PHOTO || type == EntityType.SIGNATURE) return false;
        // Task 0205 (R1): what OCR reads on a cover, or a speck, is no readable digit; any other digit still counts.
        if (OcrLabelBinding.readableDigitIn(words, box, covers(targets, page))) return false;
        for (RedactionTarget t : targets) {
            if (t.pageNumber() != page || t.kept() != null || t.width() <= 0 || t.height() <= 0) continue;
            // T37: the cover's own shape (a turned cover's, never its upright box).
            double inside = t.areaWithin(box.left(), box.top(), box.width(), box.height());
            if (inside > 0 && inside >= COVER_INSIDE * t.area()) return true;
        }
        return false;
    }

    /** Task 0205: the covers applied in full on {@code page} of the checked file (a cover keeping digits is not one). */
    static List<BoundingBox> covers(List<RedactionTarget> targets, int page) {
        // T37: a turned cover is left out. Its upright box would excuse a digit in its corners, which are not black; a
        // digit read on the turned cover itself then counts as readable, so the check holds rather than passes.
        return targets.stream().filter(t -> t.pageNumber() == page && t.kept() == null && !t.isTurned()
                        && t.width() > 0 && t.height() > 0)
                .map(t -> BoundingBox.of(t.left(), t.top(), t.width(), t.height())).toList();
    }

    /** Task 0205 (R4): three or more mask signs, then at most four digits ("*****1234", "XXXX 1234"). */
    private static final java.util.regex.Pattern MASKED_LAST_FOUR =
            java.util.regex.Pattern.compile("[*Xx•#]{3,}[ -]?\\d{1,4}");

    /**
     * Task 0205 (R4, design chat 09:36): an account item whose own characters are a number masked by its sender to its
     * last four, where the page's words in the box hold four digits or fewer: the visible last four, not a hold and
     * not a cover. Account kinds only; a masked SSN or ITIN keeps its own rules (0176).
     */
    static boolean maskedAccountLastFour(EntityType type, VisionPageResult.Item item,
                                         TextExtractionPort.PageText words) {
        return (type == EntityType.BANK_ACCOUNT_NUMBER || type == EntityType.CREDIT_CARD_NUMBER)
                && item.text() != null && MASKED_LAST_FOUR.matcher(item.text().strip()).matches()
                && words != null && OcrLabelBinding.digitsIn(words, VisionFindings.widened(item.box())) <= 4;
    }

    /** Task 0220: a run of digits with only spaces or dashes between them. */
    private static final java.util.regex.Pattern DIGIT_RUN = java.util.regex.Pattern.compile("\\d(?:[ -]?\\d)*");

    /**
     * Task 0220 (design chat 22:11, v6-05): a card item from the final check's vision is no hit where the model gave
     * characters with a digit, and neither those characters nor the finished page's words in its box hold a card number
     * shape. Blank characters, the page's words unknown, or any card shape in either reading: held as before.
     */
    static boolean cardWithoutACardShape(EntityType type, VisionPageResult.Item item, TextExtractionPort.PageText words) {
        if (type != EntityType.CREDIT_CARD_NUMBER || item.kind() != Kind.CREDIT_CARD_NUMBER || item.checkLine()
                || words == null || item.text() == null || item.text().chars().noneMatch(Character::isDigit)) {
            return false;
        }
        return !cardShape(item.text())
                && !cardShape(OcrLabelBinding.textIn(words, VisionFindings.widened(item.box())).text());
    }

    /**
     * Task 0220: 13 to 19 digits in one run (spaces or dashes allowed) passing the Luhn check. A longer run counts when
     * any 13 to 19 digits in a row inside it pass, so a card glued to another number still has its shape.
     */
    static boolean cardShape(String text) {
        if (text == null) return false;
        java.util.regex.Matcher run = DIGIT_RUN.matcher(text);
        while (run.find()) {
            String digits = run.group().replaceAll("[ -]", "");
            for (int length = 13; length <= Math.min(19, digits.length()); length++) {
                for (int from = 0; from + length <= digits.length(); from++) {
                    if (CardCheck.passes(digits.substring(from, from + length))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Task 0221: the closed list of another number's label words, each followed by a number word. */
    private static final Set<String> OTHER_NUMBER_LABELS = Set.of("contract", "member", "owner", "account", "acct",
            "policy", "loan", "reference", "ref", "order", "invoice", "confirmation");
    private static final Set<String> NUMBER_WORDS = Set.of("number", "no", "num", "nbr", "nr", "#");
    /** Task 0221: a word that makes a label an ID's (or an SSN's or ITIN's): such a label is never another number's. */
    private static final Set<String> ID_LABEL_WORDS = Set.of("driver", "drivers", "licence", "license", "lic", "dl",
            "dln", "id", "identification", "ident", "passport", "permit", "ssn", "itin", "social", "tin", "taxpayer");

    /**
     * Task 0221 (design chat 22:52, v6-05): an ID item from the final check's vision is no hit where all hold: the
     * model gave characters with a digit; its label (the model's label words, or the page's words left of it on its row
     * when the model gave none) is another number's (contract, member, owner, account, policy, loan, reference, order,
     * invoice or confirmation, then number, no. or #); no ID label word in the model's label, the page's row label or
     * the page's words in the box; and neither the characters nor the page's words in the box hold an SSN or ITIN
     * shape (9 digits in one run) or a card shape. Anything else: held as before.
     */
    static boolean idUnderAnotherNumbersLabel(VisionPageResult.Item item, TextExtractionPort.PageText words) {
        if (item.kind() != Kind.GOVERNMENT_ID || item.checkLine() || words == null || item.text() == null
                || item.text().chars().noneMatch(Character::isDigit)) {
            return false;
        }
        String model = item.labelWords() == null ? "" : item.labelWords();
        String row = OcrLabelBinding.rowLabelLeftOf(words, item.box());
        if (!anotherNumbersLabel(model.isBlank() ? row : model) || idLabelWord(model) || idLabelWord(row)) return false;
        String inBox = OcrLabelBinding.textIn(words, VisionFindings.widened(item.box())).text();
        if (idLabelWord(inBox)) return false;
        for (String reading : List.of(item.text(), inBox)) {
            if (nineDigitRun(reading) || cardShape(reading)) return false;
        }
        return true;
    }

    private static List<String> labelTokens(String label) {
        if (label == null) return List.of();
        return java.util.Arrays.stream(label.toLowerCase(Locale.ROOT).replace("#", " # ").split("[^a-z0-9#]+"))
                .filter(t -> !t.isEmpty()).toList();
    }

    static boolean anotherNumbersLabel(String label) {
        List<String> tokens = labelTokens(label);
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (OTHER_NUMBER_LABELS.contains(tokens.get(i)) && NUMBER_WORDS.contains(tokens.get(i + 1))) return true;
        }
        return false;
    }

    static boolean idLabelWord(String text) {
        return labelTokens(text).stream().anyMatch(ID_LABEL_WORDS::contains);
    }

    /** Task 0221: an SSN's or ITIN's shape, 9 digits in one run (spaces or dashes allowed). */
    static boolean nineDigitRun(String text) {
        if (text == null) return false;
        java.util.regex.Matcher run = DIGIT_RUN.matcher(text);
        while (run.find()) {
            if (run.group().replaceAll("[ -]", "").length() == 9) return true;
        }
        return false;
    }

    /**
     * Task 0205 (R6): with a looped answer a person already checks the whole page, so an item without its own
     * characters whose box holds no readable value of its kind is not also held as a box (it would only propose a
     * cover in the wrong place). A valid value of the kind read in the box, or the page's words unknown: held.
     */
    private static boolean onlyTheLoop(boolean looped, VisionPageResult.Item item, VisionFindings.Decision decision) {
        if (!looped || item.checkLine() || (item.text() != null && !item.text().isBlank()) || decision == null) {
            return false;
        }
        String reason = decision.reason();
        return ReasonCode.CHARACTERS_UNSURE.name().equals(reason) || ReasonCode.SHAPE_NOT_VALID.name().equals(reason)
                || ReasonCode.BOX_WORDS_NOT_KIND.name().equals(reason);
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

    private static BufferedImage decode(PageImagePort.PageImage image) {
        try {
            return ImageIO.read(new ByteArrayInputStream(image.png()));
        } catch (IOException e) {
            return null;
        }
    }

    private static double black(BufferedImage image, BoundingBox box) {
        int x1 = (int) Math.round(box.left() * image.getWidth());
        int x2 = (int) Math.min(image.getWidth(), Math.round((box.left() + box.width()) * image.getWidth()));
        int y1 = (int) Math.round(box.top() * image.getHeight());
        int y2 = (int) Math.min(image.getHeight(), Math.round((box.top() + box.height()) * image.getHeight()));
        long all = 0;
        long dark = 0;
        for (int y = y1; y < y2; y++) {
            for (int x = x1; x < x2; x++) {
                int rgb = image.getRGB(x, y);
                all++;
                if ((rgb >> 16 & 0xFF) < BLACK && (rgb >> 8 & 0xFF) < BLACK && (rgb & 0xFF) < BLACK) dark++;
            }
        }
        // Too small to judge: believed, for a person to look at.
        return all == 0 ? 0 : (double) dark / all;
    }

    private static Kind kind(String name) {
        try {
            return Kind.valueOf(name);
        } catch (IllegalArgumentException unknown) {
            return Kind.SIGNATURE; // not one of the second check's kinds
        }
    }

    private static TechnicalFailureCode failure(String code) {
        if (LvErrorCode.AI_001.code().equals(code)) return TechnicalFailureCode.AI_UNAVAILABLE;
        if (LvErrorCode.AI_002.code().equals(code)) return TechnicalFailureCode.AI_TIMEOUT;
        if (LvErrorCode.AI_003.code().equals(code)) return TechnicalFailureCode.AI_RATE_LIMITED;
        return TechnicalFailureCode.AI_REJECTED;
    }

    private static String inOrder(Set<String> found) {
        List<String> ordered = allKindCodes();
        ordered.retainAll(found);
        // Task 0150: stored as the finding's detector version; cut to fit with a mark rather than fail.
        return com.securedoc.platform.domain.finding.DetectorSource.fitted(String.join(",", ordered));
    }

    /** Task 0150: every kind code the second check can name, in order. */
    public static List<String> allKindCodes() {
        List<String> ordered = new ArrayList<>(CODES.values());
        ordered.add(UNREAD);
        return ordered;
    }

    /** Task 0150: the detector version for these kind codes, as a second-check finding stores it. */
    public static String versionFor(Set<String> found) {
        return inOrder(found);
    }

    private static Map<Kind, String> codes() {
        Map<Kind, String> codes = new LinkedHashMap<>();
        codes.put(Kind.SSN, "SSN");
        codes.put(Kind.DATE_OF_BIRTH, "DOB");
        codes.put(Kind.CREDIT_CARD_NUMBER, "CARD");
        codes.put(Kind.CREDIT_SCORE, "SCORE");
        codes.put(Kind.BANK_ACCOUNT, "ACCOUNT");
        codes.put(Kind.ROUTING_NUMBER, "ROUTING");
        codes.put(Kind.GOVERNMENT_ID, "ID");
        codes.put(Kind.FACE_PHOTO, "FACE");
        codes.put(Kind.CVV, "CVV"); // task 0217
        return codes;
    }

    /**
     * Task 0265 (design chat 6 Dec 19:12): the box a held vision item waits with, cut back past label words and other
     * values on its rows ({@link OcrLabelBinding#heldBoxCut}); the model's box when the page has no words.
     */
    static BoundingBox heldBox(VisionPageResult.Item item, EntityType type, TextExtractionPort.PageText onWords, int number) {
        if (onWords == null) return item.box();
        BoundingBox cut = OcrLabelBinding.heldBoxCut(onWords, type, item.box(), item.text());
        if (DebugTrace.on() && !cut.equals(item.box())) {
            DebugTrace.record(number, "vision.heldBoxCut", DebugTrace.data("kind", type == null ? null : type.name(),
                    "from", List.of(item.box().left(), item.box().width()), "to", List.of(cut.left(), cut.width())));
        }
        return cut;
    }
}
