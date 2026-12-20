package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.decide.shapes.CardCheck;
import com.securedoc.platform.domain.text.LookAlikes;
import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.application.pipeline.PageBatchFiles;
import com.securedoc.platform.application.detection.ownlabel.Outcome;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.detection.ownlabel.ValueShape;
import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.finding.FindingPlacement.How;
import com.securedoc.platform.domain.finding.FindingPlacement.Method;
import com.securedoc.platform.domain.finding.FindingPlacement.Reader;
import com.securedoc.platform.domain.vision.VisionPageResult;

import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;

import java.io.DataInputStream;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Task 0064: the findings of the vision model and the signature detector, and their merging with the text path's by
 * place on the page (one finding per box). Kinds, places and confidence only; never a value.
 */
public final class VisionFindings {

    /**
     * The model states no confidence. A finding only it made gets this one, below the default auto-redact threshold
     * (0.80), so a person sees it first (owner, 0040 answer 2: "a false flag only goes to review").
     */
    static final double VISION_CONFIDENCE = 0.75;
    /** Task 0092: after the kind's name in the file of a vision job. */
    private static final String CHECK_LINE = "+LINE";
    private static final double AGREEMENT_BOOST = 0.05;
    /** Every side of a vision box, as a share of the page: the box must cover the whole value. */
    private static final double MARGIN = 0.004;
    private static final double SAME_KIND_OVERLAP = 0.3;
    private static final double OTHER_KIND_IOU = 0.5;
    /** A box far larger than the other is not the same place: it stays a finding of its own, for a person. */
    private static final double MAX_AREA_RATIO = 10;
    /** Task 0131: the share of the smaller box inside the larger for the same value on one row. */
    private static final double SAME_VALUE_INSIDE = 0.8;
    /** Task 0131: a box at most this many times the other's height is on the same row. */
    private static final double SAME_ROW_HEIGHTS = 3;

    private VisionFindings() {
    }

    /** The page's vision findings, of the kinds the entity redacts; a page that needs a person says so. */
    static List<Candidate> of(VisionPageResult result, TenantRedactionPolicy policy) {
        return of(result, policy, null, false, LocalDate.now(ZoneOffset.UTC));
    }

    /**
     * As {@link #of(VisionPageResult, TenantRedactionPolicy)}, with what the page's text shows inside each box. Task 0163
     * (owner decisions D1, D2, E1): the model only proposes; each box is decided by the own-label rule on the page's words
     * ({@link #decide}). The score is a number for the logs only.
     *
     * @param page        the page's text with word places; null: none (every item then goes to a person)
     * @param handwriting the page was routed for handwriting; task 0163: no longer part of the decision (it switched
     *                    the date drop off on almost every scanned page, 0161 M20)
     */
    static List<Candidate> of(VisionPageResult result, TenantRedactionPolicy policy, PageText page, boolean handwriting,
                              LocalDate today) {
        List<Candidate> found = new ArrayList<>();
        boolean boxNotValid = false;
        boolean notOnPage = false;
        boolean boxOnLetters = false;
        for (VisionPageResult.Item item : result.items()) {
            // Task 0222 (design chat 5 Dec 00:19; v6-16): an item whose box can't be built never stops the document.
            // It is left out, and its page goes to a person (one page check, its cause named).
            try {
                com.securedoc.platform.application.find.FindLog.takeReason(null);
                Candidate c = fromItem(item, result, policy, page, today);
                String dropReason = com.securedoc.platform.application.find.FindLog.takeReason(
                        com.securedoc.platform.application.find.FindLog.DROPPED);
                if (c != null) found.add(c);
                if (c != null && boxOnLettersToPerson && boxOnLettersOnly(item, page)) boxOnLetters = true;
                // Task 0225 (design chat 5 Dec 11:05, 11:40): an item of a kind that is on, whose own characters (a value)
                // stand nowhere on the page's words, holds its page (one page check, its cause named) unless its box is
                // trusted: on the value shown another way (boxTrusted). A box on other readable words loses its rule-outs.
                if (ownCharactersNowhere(item, page) && !boxTrusted(item, item.box(), page, false)
                        && type(item.kind(), policy.enabledEntityTypes()) != null) {
                    notOnPage = true;
                } else if (c == null && noValueInBox(item, policy, page, today)) {
                    // A trusted box whose words decide no value: never dropped either (design chat 12:20, (b)).
                    notOnPage = true;
                } else if (c == null) {
                    // Find's record: an item of a kind that is on, read by the model and left visible, with why.
                    EntityType kind = type(item.kind(), policy.enabledEntityTypes());
                    if (kind != null) {
                        com.securedoc.platform.application.find.FindLog.visible(result.page(), kind, item.box(),
                                com.securedoc.platform.domain.find.FindResult.Source.VISION, dropReason);
                    }
                }
            } catch (com.securedoc.platform.domain.error.CodedArgumentException e) {
                if (e.lvCode() != com.securedoc.platform.domain.error.LvErrorCode.REV_006) throw e;
                log.warn("VISION_BOX_NOT_VALID page={} kind={}", result.page(), item.kind());
                boxNotValid = true;
            }
        }
        if (boxNotValid) found.add(boxNotValid(result.page(), List.of(result.model())));
        if (notOnPage && result.read() && !result.incomplete()) {
            found.add(unread(result.page(), "ITEM_NOT_PLACED", List.of(result.model())));
        } else if (boxOnLetters && result.read() && !result.incomplete()) {
            found.add(unread(result.page(), BOX_ON_LETTERS, List.of(result.model())));
        }
        if (!result.read()) {
            found.add(unread(result.page(), result.code() == null ? result.reason() : result.code(), List.of()));
        } else if (result.incomplete()) {
            // Task 0190: a page read in part says so (READ_IN_PART); otherwise an item the model could not place.
            found.add(unread(result.page(), result.reason() != null ? result.reason() : "ITEM_NOT_PLACED",
                    List.of(result.model())));
        }
        return found;
    }

    /**
     * Task 0225 (C's proposal on the design chat's 11:40): the model's box can be trusted where its own characters stand
     * nowhere on the page's words, because the value is shown there another way: the box's words share a run of
     * {@link #MIN_COVER_CHARACTERS} characters with the model's (OCR read the same value differently), the box's words
     * hold no digit (handwriting or a cell OCR misread as letters or signs, a label, a machine-readable line's fillers:
     * no other value there; today's rules decide), or the box lies on a cover whose own finding's characters match the
     * model's ({@code onACover}, the final check: that covered value). A box on another readable value is not trusted.
     */
    public static boolean boxTrusted(VisionPageResult.Item item, BoundingBox box, PageText page, boolean onACover) {
        if (page == null || box == null || item == null || item.text() == null) return true;
        String inBox = OcrLabelBinding.textIn(page, box).text();
        if (inBox.chars().noneMatch(Character::isDigit) || onACover) return true;
        return sharesARun(characters(inBox), characters(item.text()), MIN_COVER_CHARACTERS);
    }

    /**
     * Task 0225 (design chat 5 Dec 11:05, 12:20 (b)): an item of a kind that is on, whose own characters stand nowhere on
     * the page's words, and whose (trusted) box holds no value (the page's words there decide nothing, no digit): it is
     * never dropped, its page goes to a person. A rule-out on the box's own words still drops.
     */
    private static boolean noValueInBox(VisionPageResult.Item item, TenantRedactionPolicy policy, PageText page,
                                        LocalDate today) {
        if (!ownCharactersNowhere(item, page)) return false;
        EntityType type = typeOf(item, item.box(), page, policy.enabledEntityTypes());
        return type != null && decide(type, item.box(), page, item.checkLine(), today,
                OwnLabelRule.LastFour.detect(policy.maskSsnLastFour()), item) == null
                && OcrLabelBinding.textIn(page, item.box()).text().chars().noneMatch(Character::isDigit);
    }

    /**
     * The cause of the page check {@link #boxOnLettersOnly} raises: its own, so what it adds is counted apart from an item
     * placed nowhere. A person who dismisses it has not finished the page, as for an item placed nowhere.
     */
    public static final String BOX_ON_LETTERS = "BOX_ON_LETTERS";

    private static volatile boolean boxOnLettersToPerson =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.BOX_ON_LETTERS_TO_PERSON_DEFAULT);

    /**
     * Whether an item whose box is on letters only, its digits nowhere on the page, also sends its page to a person
     * ({@link #boxOnLettersOnly}). Off: the box alone decides, as before.
     */
    public static void boxOnLettersToPerson(boolean on) {
        boxOnLettersToPerson = on;
    }

    public static boolean boxOnLettersToPerson() {
        return boxOnLettersToPerson;
    }

    /**
     * The model read a value with digits, the page's words hold those digits nowhere, and the words in its box are letters
     * only (a label, or a cell OCR read as stray letters): the box is not on the value as read, and a person sees the
     * whole page. Signs in the box ("=") may be the value as OCR read it, so they do not count.
     */
    static boolean boxOnLettersOnly(VisionPageResult.Item item, PageText page) {
        if (page == null || item.box() == null || item.text() == null || item.text().chars().noneMatch(Character::isDigit)
                || !ownCharactersNowhere(item, page)) {
            return false;
        }
        return lettersOnly(item.box(), page);
    }

    /** The page's words inside {@code box} are letters only (a label), punctuation and spaces aside. */
    private static boolean lettersOnly(BoundingBox box, PageText page) {
        if (page == null || box == null) return false;
        String inBox = OcrLabelBinding.textIn(page, box).text();
        return inBox.chars().anyMatch(Character::isLetter)
                && inBox.chars().allMatch(ch -> Character.isLetter(ch) || Character.isWhitespace(ch) || ".,:()'".indexOf(ch) >= 0);
    }

    /** The share of the page's width a held box may reach along its row to its value. */
    static final double ROW_VALUE_REACH = 0.4;

    /** A gap wider than this many word heights between two words of a row parts one field from the next. */
    static final double FIELD_GAP_HEIGHTS = 3;

    /**
     * The value of {@code box}'s row: walking along the row away from the box, words close together still belong to the
     * label; the first word with a digit is the value, taken when it reads as a value of {@code type} (of its shape, or
     * with as many digits as the model read: OCR may misread one, the person decides). A word of letters after a wide
     * gap is the next field's label, and the walk stops there, so a two-column form's other value is never reached;
     * nor is anything beyond {@link #ROW_VALUE_REACH}. The right side is walked first, as a form's value follows its
     * label. Null when none.
     */
    static BoundingBox rowValueOfItsShape(BoundingBox box, PageText page, EntityType type, VisionPageResult.Item item,
                                          LocalDate today) {
        if (page == null || box == null || type == null || item == null || item.text() == null) return null;
        int ownDigits = characters(item.text()).replaceAll("\\D", "").length();
        if (ownDigits == 0) return null;
        double boxRight = box.left() + box.width();
        List<OcrLabelBinding.Word> right = new ArrayList<>();
        List<OcrLabelBinding.Word> left = new ArrayList<>();
        for (OcrLabelBinding.Word w : OcrLabelBinding.words(page)) {
            if (!com.securedoc.platform.application.detection.ownlabel.PageRows.sameRow(box.top(), box.height(), w.top(),
                    w.height())) {
                continue;
            }
            if (w.left() >= boxRight) right.add(w);
            else if (w.right() <= box.left()) left.add(w);
        }
        right.sort(java.util.Comparator.comparingDouble(OcrLabelBinding.Word::left));
        left.sort(java.util.Comparator.comparingDouble(OcrLabelBinding.Word::right).reversed());
        OcrLabelBinding.Word value = valueAlong(right, boxRight, true, type, ownDigits, today);
        if (value == null) value = valueAlong(left, box.left(), false, type, ownDigits, today);
        return value == null ? null : BoundingBox.of(value.left(), value.top(), value.width(), value.height());
    }

    /** The walk of {@link #rowValueOfItsShape} along one side, {@code words} ordered away from the box's edge {@code from}. */
    private static OcrLabelBinding.Word valueAlong(List<OcrLabelBinding.Word> words, double from, boolean rightwards,
                                                   EntityType type, int ownDigits, LocalDate today) {
        double edge = from;
        for (OcrLabelBinding.Word w : words) {
            double gap = rightwards ? w.left() - edge : edge - w.right();
            if (Math.abs(from - (rightwards ? w.left() : w.right())) > ROW_VALUE_REACH) return null;
            if (w.hasDigit()) {
                String read = characters(w.raw());
                boolean ofItsKind = OwnLabelRule.shapeOf(type, read, today) != ValueShape.NONE
                        || read.replaceAll("\\D", "").length() == ownDigits;
                return ofItsKind ? w : null;
            }
            if (gap > FIELD_GAP_HEIGHTS * w.height()) return null;
            edge = rightwards ? w.right() : w.left();
        }
        return null;
    }

    /** One vision item as a finding (see {@link #of}); null when it is no value. Its box may not be valid (0222). */
    private static Candidate fromItem(VisionPageResult.Item item, VisionPageResult result, TenantRedactionPolicy policy,
                                      PageText page, LocalDate today) {
        // Task 0194: a box with no word, a row away from the model's own characters, is moved onto them.
        BoundingBox box = placedOnOwnCharacters(widenedOffOtherRows(item.box(), page, item.text()), page, item);
        // Task 0195: a box beside the value the model read, on its row, is moved onto it (the page's words decide).
        BoundingBox onValue = placedByOwnCharacters(item, box, page);
        if (onValue != null) {
            if (DebugTrace.on()) {
                DebugTrace.record(page.pageNumber(), "vision.placedByOwnCharacters", DebugTrace.data("kind",
                        item.kind().name(), "from", List.of(box.left(), box.top(), box.width(), box.height()),
                        "to", List.of(onValue.left(), onValue.top(), onValue.width(), onValue.height())));
            }
            box = onValue;
        }
        // Task 0225: the box only picks the row; the item is placed on its own characters wherever they stand.
        box = placedAnywhereByOwnCharacters(item, box, page);
        EntityType type = typeOf(item, box, page, policy.enabledEntityTypes());
        if (type == null) return null;
        Decision decision = decide(type, box, page, item.checkLine(), today,
                OwnLabelRule.LastFour.detect(policy.maskSsnLastFour()), item);
        if (decision == null) return null;
        // Task 0198: a covered item covers the whole of its value (v6-16: a box half a row high).
        // A held item's box also takes in the whole value it reaches, so a person's yes covers all of it (a box that
        // stands mostly on the row above would otherwise cover that row and leave the value half covered). A held box
        // the page's words already moved onto its value grows over the value's words only: the model's text may also
        // hold label words ("ending in 5130"), and a yes must not cover those.
        if (decision.reason() == null) {
            box = coverWholeValue(box, page, item);
        } else if (heldCoverWholeValue) {
            box = onValue == null ? coverWholeValue(box, page, item) : OcrLabelBinding.withValueWords(page, box);
        }
        // A held box on its label's letters only is the box a person sees: it also takes in the row's value of the
        // item's kind, so a yes covers the value and not the label alone.
        if (decision.reason() != null && heldBoxOntoRowValue && lettersOnly(box, page)) {
            BoundingBox value = rowValueOfItsShape(box, page, type, item, today);
            if (value != null) box = union(box, value);
        }
        FindingPlacement placement = modelBox(box, item.checkLine());
        // Task 0163 (audit bug 3): a kind the entity turned off is never covered as the kind it can't be told from.
        // Task 0188: an ITIN known by its value (9xx) is no stand-in.
        if (stoodIn(item.kind(), type) && !(type == EntityType.ITIN && itinByValue(item, box, page))) {
            placement = FindingPlacement.forPerson(Reader.VISION, placement.method(), How.MODEL_BOX,
                    FindingPlacement.KIND_UNSURE);
        }
        placement = placement.decided(decision.reason(), decision.labelWords());
        return new Candidate(type, FindingLocation.withBounds(result.page(), 0, 0, box),
                decision.reason() == null ? OcrLabelBinding.LABEL_BOUND_CONFIDENCE : VISION_CONFIDENCE, item.checkLine() ? new DetectorSource("check-line", "1")
                : new DetectorSource("vision", DetectorSource.fitted(result.model().version())), // task 0150
                FindingOrigin.of(DetectionPath.VISION, item.checkLine() ? List.of() : List.of(result.model())),
                placement);
    }

    /** Task 0222: the cause of a page check for an item whose box was not valid (an LV code, shown as one). */
    static final String BOX_NOT_VALID = com.securedoc.platform.domain.error.LvErrorCode.REV_006.code();

    /**
     * Task 0222 (design chat 5 Dec 00:19): a page with a vision item whose box could not be built goes to a person; the
     * document is never stopped for it.
     */
    public static Candidate boxNotValid(int page, List<AiModel> models) {
        return unread(page, BOX_NOT_VALID, models);
    }

    /**
     * Task 0193 B1 (design chat 3 Dec 23:48; v6-06): a text proposal (the AI's) that waits for a person only for want of
     * a label the page shows ({@code LABEL_NOT_RECOGNISED}) is covered at its own place when the vision model read the
     * same value: an item of the same kind whose characters are exactly the page's characters at the proposal's place,
     * whose own label words give the kind's own label and a valid shape by the own-label rule ({@link #ownWords}), and
     * whose box lies across the proposal's and on its row or at most one box height away (the model's box one row off).
     * Two readers agree on the characters and one read the label. Any other reason, kind or reading stays as it was.
     */
    static List<Candidate> agreedWithVision(List<Candidate> text, VisionPageResult result, PageText page,
                                            TenantRedactionPolicy policy, LocalDate today) {
        if (page == null || result == null || !result.read() || text.isEmpty()) return text;
        List<Candidate> out = new ArrayList<>(text.size());
        for (Candidate c : text) {
            String label = visionAgrees(c, result, page, policy, today);
            out.add(label != null ? covered(c, label) : c);
        }
        return out;
    }

    /** The vision item's own label words when one agrees ({@link #agreedWithVision}); null when none does. */
    private static String visionAgrees(Candidate c, VisionPageResult result, PageText page,
                                        TenantRedactionPolicy policy, LocalDate today) {
        FindingPlacement p = c.placement();
        FindingLocation at = c.location();
        if (p == null || !ReasonCode.LABEL_NOT_RECOGNISED.name().equals(p.reason())
                || at.pageNumber() != result.page() || !at.hasBoundingBox()
                || at.startOffset() < 0 || at.endOffset() > page.text().length() || at.startOffset() >= at.endOffset()) {
            return null;
        }
        String onPage = page.text().substring(at.startOffset(), at.endOffset());
        OwnLabelRule.LastFour lastFour = OwnLabelRule.LastFour.detect(policy.maskSsnLastFour());
        for (VisionPageResult.Item item : result.items()) {
            if (item.text() == null || item.labelWords() == null || item.checkLine() || item.box() == null) continue;
            if (type(item.kind(), policy.enabledEntityTypes()) != c.type()) continue;
            if (!characters(onPage).equals(characters(item.text())) || characters(onPage).isEmpty()) continue;
            if (!near(at.boundingBox(), item.box()) && !near(item.box(), at.boundingBox())) continue;
            Outcome own = ownWords(c.type(), item, today, lastFour);
            if (own.covers()) {
                log.info("VISION_AGREES kind={} page={}", c.type(), at.pageNumber());
                return own.labelWords();
            }
        }
        return null;
    }

    private static Candidate covered(Candidate c, String label) {
        FindingPlacement p = c.placement();
        return new Candidate(c.type(), c.location(), Math.max(c.confidence(), OcrLabelBinding.LABEL_BOUND_CONFIDENCE),
                c.source(), c.origin(), new FindingPlacement(p.reader(), p.method(), p.how(), null, p.placedBy(),
                p.placedAt(), label), c.valueFingerprint(), c.kindKey(), c.evidence());
    }

    /**
     * Task 0165 (E5, D9): the final check's reading of a model's box on the redacted copy, decided as in detection
     * ({@link #decide}, the box widened the same way). Null: no value there. Task 0365: a box with no label the rules
     * know holds a value of a valid shape for a person ({@code LABEL_NOT_RECOGNISED}), as in detection (0168 part 3).
     */
    public static Decision decideModelBox(EntityType type, BoundingBox box, PageText page, boolean checkLine,
                                          LocalDate today) {
        return decideModelBox(type, box, page, checkLine, today, false);
    }

    /**
     * Task 0176: as {@link #decideModelBox(EntityType, BoundingBox, PageText, boolean, LocalDate)}, with "Treat labeled
     * last-four SSNs as sensitive": on, an SSN masked to its last four that is still readable under its own SSN label is
     * a value left readable (a covered one has no digits left in the finished page's words: no hit).
     */
    public static Decision decideModelBox(EntityType type, BoundingBox box, PageText page, boolean checkLine,
                                          LocalDate today, boolean maskSsnLastFour, VisionPageResult.Item item) {
        // Task 0197 (real-v3 ID cards: the NAME row held as a licence): 0195's drops where both readers agree hold for
        // the final check's own reading too: no number in the page's words nor in the model's characters, or both
        // naming the same label of something else.
        BoundingBox wide = widened(box);
        if (dateNotOfThisKind(type, wide, page, checkLine, item)) return null;
        if (stateIdOnFormW2(type, wide, page, checkLine, item)) return null;
        if (noNumberEither(type, wide, page, checkLine, item) || noScoreEither(type, wide, page, checkLine, item)
                || otherLabelEither(type, wide, page, checkLine, today,
                OwnLabelRule.LastFour.finalCheck(maskSsnLastFour), item)) {
            return null;
        }
        Decision decision = decideModelBox(type, box, page, checkLine, today, maskSsnLastFour);
        // Task 0229 (b): in the final check too, the model's own label over the page's label of something else: held.
        return decision != null ? decision : ownLabelOverAnother(type, wide, page, checkLine, today,
                OwnLabelRule.LastFour.finalCheck(maskSsnLastFour), item);
    }

    /**
     * As above, without the model's own reading of the item. Task 0365 (NA-0034, design chat 13 Dec 16:50; fail closed):
     * a readable value of a valid shape whose label the rules don't recognise ({@code LABEL_NOT_RECOGNISED}) is held for
     * a person, never let go. Since 0165 it was "no value", so an OCR wobble beside the label ("number||'") let a voided
     * check's account number be delivered.
     */
    public static Decision decideModelBox(EntityType type, BoundingBox box, PageText page, boolean checkLine,
                                          LocalDate today, boolean maskSsnLastFour) {
        BoundingBox wide = widened(box);
        Decision decision = decide(type, wide, page, checkLine, today, OwnLabelRule.LastFour.finalCheck(maskSsnLastFour));
        if (decision != null && ReasonCode.LABEL_NOT_RECOGNISED.name().equals(decision.reason())
                && !holdsUnrecognised(type, wide, page, decision.labelWords())) {
            return null;
        }
        return decision;
    }

    /**
     * Task 0365, narrowed (B's Lambda round 20261213-233456: an ITIN, its kind off, held as a licence and accepted as
     * proposed). A value with no label the rules know is held, except nine digits starting with 9 proposed as another
     * kind: an ITIN (task 0188), never a licence or an account; its own kind decides it, on or off. A date of birth with
     * no label the rules know stays held (0168's ID card whose label OCR did not read).
     */
    static boolean holdsUnrecognised(EntityType type, BoundingBox box, PageText page) {
        String words = page == null ? "" : OcrLabelBinding.textIn(page, box).text();
        return type == EntityType.ITIN || !OwnLabelRule.itinValue(words == null ? "" : words.strip());
    }

    /**
     * Task 0386 q6 (BANK-ADR-003: no Review from unlabelled numeric evidence): a number is held only with some evidence
     * beyond its shape: label-like words before it on its row ({@code labelWords}: they end like a label, 0168) or a
     * check on the page (NA-0034: a voided check's account number, its check line broken by OCR's stray marks). A lone
     * number proposed by the model is let go, as before 0365. A date of birth stays held (0168's ID card), except beside
     * an ID card's issue or expiry field number (task 0365 (a), {@link OcrLabelBinding#otherDateFieldCodeLeftOf}).
     */
    static boolean holdsUnrecognised(EntityType type, BoundingBox box, PageText page, String labelWords) {
        if (!holdsUnrecognised(type, box, page)) return false;
        // Task 0365 (a) (B's bar, v6d-05): a date beside an issue or expiry field number is that date, not a birth date.
        if (type == EntityType.DATE_OF_BIRTH) return !OcrLabelBinding.otherDateFieldCodeLeftOf(page, box);
        return (labelWords != null && !labelWords.isBlank()) || (page != null && checkOnPage(page.text()));
    }

    /**
     * A check on the page: "VOID" in capitals as its own word (C's second look: "null and void", "void where prohibited"
     * on a contract are no check), "pay to the order of", MICR symbols, or a check's number caption.
     */
    private static final java.util.regex.Pattern CHECK_WORDS = java.util.regex.Pattern.compile(
            "(?<![A-Za-z])VOID(?![A-Za-z])|(?i)(?<![a-z])(?:pay\\s+to\\s+the\\s+order|check\\s+(?:no|number|#)|cheque)(?![a-z])"
                    + "|[\\u2446-\\u2449]");

    static boolean checkOnPage(String text) {
        return text != null && CHECK_WORDS.matcher(text).find();
    }

    /**
     * Task 0147: the ID-like kinds a case's own number can be taken for (as on the text path). Task 0163 (audit bug 4,
     * 0160 V23): ITIN too, the kind an SSN item becomes when the entity has only ITIN on.
     */
    private static final Set<EntityType> ID_LIKE = java.util.EnumSet.of(EntityType.BANK_ACCOUNT_NUMBER,
            EntityType.BANK_ROUTING_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER, EntityType.SSN,
            EntityType.ITIN, EntityType.NATIONAL_ID_NUMBER);

    /**
     * Task 0147 (owner, D14 to D16) on the vision path: a box whose words are the case's own value (matched loosely) is
     * not an ID-like finding, and a bank number needs bank words on its page (a check line's own items are bank
     * context themselves). Without the page's words nothing is dropped (fail closed).
     */
    static List<Candidate> notOwnNorWithoutBank(List<Candidate> found, PageText page, Set<String> ownValues) {
        if (page == null || found.isEmpty()) return found;
        boolean bank = BankContext.present(page.text());
        List<Candidate> out = new ArrayList<>(found.size());
        for (Candidate c : found) {
            boolean checkLine = c.source() != null && "check-line".equals(c.source().detectorName());
            if (BankContext.bankKind(c.type()) && !bank && !checkLine) continue;
            BoundingBox box = c.location().hasBoundingBox() ? c.location().boundingBox() : null;
            if (box != null && ID_LIKE.contains(c.type()) && ownValues != null && !ownValues.isEmpty()
                    && !CaseValuePlaces.in(OcrLabelBinding.textIn(page, widened(box)).text(), ownValues).isEmpty()) {
                continue;
            }
            out.add(c);
        }
        return out;
    }

    /** Task 0163: the own-label rule's decision on one vision box. {@code reason} null: covered. */
    public record Decision(String reason, String labelWords) {
    }

    /** Kinds that are pictures, not words: the rule has nothing to read. */
    private static final Set<EntityType> PICTURES = java.util.EnumSet.of(EntityType.SIGNATURE, EntityType.FACE_PHOTO);

    /**
     * Task 0163 (D1, D2, E1), task 0168 part 3: what the own-label rule says of a vision box, from the page's words at
     * its place. Null:
     * dropped (a masked value; a weak shape under the label of something else; a date in a box of another kind; task
     * 0147's future or issue/expiry date). Neither own label nor valid shape: a person, {@code LABEL_NOT_RECOGNISED}.
     * <ul>
     *   <li>own label and valid shape: covered;</li>
     *   <li>its own label beside it, but the words in the box are no value of its kind: {@code BOX_WORDS_NOT_KIND}, the
     *   box is in the wrong place and a person draws it (E1, the v6b date of birth boxed on a first name);</li>
     *   <li>no words known or none in the box, words read unclearly, a picture kind: a person decides;</li>
     *   <li>a check-line item (the MICR line) is never dropped: covered or a person.</li>
     * </ul>
     */
    public static Decision decide(EntityType type, BoundingBox box, PageText page, boolean checkLine, LocalDate today) {
        return decide(type, box, page, checkLine, today, OwnLabelRule.LastFour.OFF);
    }

    /** Task 0176: as {@link #decide(EntityType, BoundingBox, PageText, boolean, LocalDate)}; {@code lastFour} reads a masked SSN. */
    public static Decision decide(EntityType type, BoundingBox box, PageText page, boolean checkLine, LocalDate today,
                                  OwnLabelRule.LastFour lastFour) {
        return decide(type, box, page, checkLine, today, lastFour, null);
    }

    /**
     * Task 0184: as {@link #decide(EntityType, BoundingBox, PageText, boolean, LocalDate, OwnLabelRule.LastFour)}, and the
     * model's own reading of the item ({@code item}: its characters and label words) may settle an item the page's words
     * leave to a person ({@link #lifted}).
     */
    static Decision decide(EntityType type, BoundingBox box, PageText page, boolean checkLine, LocalDate today,
                           OwnLabelRule.LastFour lastFour, VisionPageResult.Item item) {
        if (dateNotOfThisKind(type, box, page, checkLine, item)) {
            dropped(type, page, "DATE_NOT_OF_THIS_KIND");
            return null;
        }
        if (stateIdOnFormW2(type, box, page, checkLine, item)) return null;
        if (maskedCardOwnText(type, box, page, checkLine, today, item)) {
            dropped(type, page, "MASKED_OWN_TEXT");
            return null;
        }
        Decision onPage = noNumberEither(type, box, page, checkLine, item) || noScoreEither(type, box, page, checkLine, item)
                || otherLabelEither(type, box, page, checkLine, today, lastFour, item) ? null
                : decided(type, box, page, checkLine, today, lastFour, item);
        Decision lifted = lifted(type, onPage, box, page, checkLine, today, lastFour, item);
        Decision decision = lifted != null ? lifted : onPage;
        if (decision == null && onPage == null) {
            Decision twoLabels = ownLabelOverAnother(type, box, page, checkLine, today, lastFour, item);
            if (twoLabels != null) decision = twoLabels;
        }
        if (decision != null && cardDigitsAgree(type, decision, box, page, checkLine, item)) {
            decision = new Decision(null, decision.labelWords());
        }
        if (DebugTrace.on() && page != null && item != null && (item.text() != null || item.labelWords() != null)) {
            DebugTrace.record(page.pageNumber(), "vision.ownWords", DebugTrace.data("kind", type.name(),
                    "text", item.text(), "label", item.labelWords(), "lifted", lifted != null,
                    "onPageReason", onPage == null ? "DROP" : onPage.reason()));
        }
        if (DebugTrace.on() && page != null) {
            // Task 0181: the proposal, the words inside its box and the decision, in the development debug trace.
            DebugTrace.record(page.pageNumber(), "vision.proposal", DebugTrace.data("kind", type.name(),
                    "box", List.of(box.left(), box.top(), box.width(), box.height()), "checkLine", checkLine,
                    "wordsInBox", OcrLabelBinding.textIn(page, box).text(),
                    "decision", decision == null ? "DROP" : decision.reason() == null ? "COVER" : "PERSON",
                    "reason", decision == null ? null : decision.reason(),
                    "labelWords", decision == null ? null : decision.labelWords()));
        }
        return decision;
    }

    /**
     * Task 0196: for the final check's reading of a finished page, the model's box moved onto its own characters in the
     * page's words, as in detection (0194's {@link #placedOnOwnCharacters}, then 0195's {@link #placedByOwnCharacters});
     * else the box as given. A value that is covered has no words, so a box is only ever moved onto readable characters.
     */
    public static BoundingBox placedOnValue(VisionPageResult.Item item, BoundingBox box, PageText page) {
        if (item == null || page == null || item.checkLine() || item.text() == null) return box;
        BoundingBox wide = widened(box);
        BoundingBox at = placedOnOwnCharacters(wide, page, item);
        BoundingBox onValue = placedByOwnCharacters(item, at, page);
        if (onValue != null) return onValue;
        BoundingBox placed = at == wide ? box : at;
        // Task 0225: the box only picks the row (as in detection).
        return placedAnywhereByOwnCharacters(item, placed, page);
    }

    /**
     * Task 0225 (design chat 5 Dec 11:05; models that read the value but box it rows away, trap 2): a box that does not
     * hold the model's own characters (at least {@link #MIN_COVER_CHARACTERS}) is moved onto them wherever they stand on
     * the page's words: one word, or a run of up to {@link #MAX_RUN_WORDS} words on one row. Of several places, the one
     * whose row is nearest the box's (the box only picks the row). Without characters, a check line, a box already on
     * them, or characters found nowhere: the box as given.
     */
    static BoundingBox placedAnywhereByOwnCharacters(VisionPageResult.Item item, BoundingBox box, PageText page) {
        if (page == null || item == null || box == null || item.text() == null || item.checkLine()) return box;
        String own = characters(item.text());
        if (own.length() < MIN_COVER_CHARACTERS
                || sharesARun(characters(OcrLabelBinding.textIn(page, box).text()), own, MIN_COVER_CHARACTERS)) {
            return box;  // the box holds the value, or part of it as OCR read it: it stays
        }
        BoundingBox found = ownCharactersOnPage(own, box, page);
        if (found == null) return box;
        if (DebugTrace.on()) {
            DebugTrace.record(page.pageNumber(), "vision.placedAnywhere", DebugTrace.data("kind", item.kind().name(),
                    "from", List.of(box.left(), box.top(), box.width(), box.height()),
                    "to", List.of(found.left(), found.top(), found.width(), found.height())));
        }
        return widened(found);
    }

    /**
     * Task 0225: the model gave characters (at least {@link #MIN_COVER_CHARACTERS}, not a check line) that stand nowhere
     * on the page's words (no word or run of up to {@link #MAX_RUN_WORDS} words on one row holds them). Such an item is
     * never dropped: its page goes to a person (fail closed). False without page words or characters.
     */
    public static boolean ownCharactersNowhere(VisionPageResult.Item item, PageText page) {
        if (page == null || item == null || item.text() == null || item.checkLine()) return false;
        // Task 0225b (A's replay 5 Dec 18:49): only a text the model wrote with a real digit is a value. A word it writes
        // for a black bar ("REDACTED", "BLACKED OUT") gets lookalike digits from characters() (O, I, L), and was held as
        // a value standing nowhere on another value's cover; it now goes on to the checks after 0225 (a bar is covered).
        if (item.text().chars().noneMatch(c -> c >= '0' && c <= '9')) return false;
        String own = characters(item.text());
        return own.length() >= MIN_COVER_CHARACTERS && own.chars().anyMatch(Character::isDigit)
                && ownCharactersOnPage(own, null, page) == null;
    }

    /** Task 0225: {@code a} and {@code b} have a run of at least {@code n} characters in common. */
    static boolean sharesARun(String a, String b, int n) {
        if (a.length() < n || b.length() < n) return false;
        for (int i = 0; i + n <= b.length(); i++) if (a.contains(b.substring(i, i + n))) return true;
        return false;
    }

    /** Task 0225: the place of {@code own} on the page's words, the row nearest {@code box} first; null when none. */
    private static BoundingBox ownCharactersOnPage(String own, BoundingBox box, PageText page) {
        List<OcrLabelBinding.Word> words = OcrLabelBinding.words(page);
        BoundingBox best = null;
        double bestGap = Double.MAX_VALUE;
        double row = box == null ? 0 : box.top() + box.height() / 2;
        for (int i = 0; i < words.size(); i++) {
            StringBuilder run = new StringBuilder();
            OcrLabelBinding.Word first = words.get(i);
            double left = first.left(), top = first.top(), right = first.right(), bottom = first.top() + first.height();
            for (int j = i; j < Math.min(words.size(), i + MAX_RUN_WORDS); j++) {
                OcrLabelBinding.Word w = words.get(j);
                if (j > i && !OcrLabelBinding.sameRow(first, w)) break;
                run.append(w.raw());
                left = Math.min(left, w.left());
                top = Math.min(top, w.top());
                right = Math.max(right, w.right());
                bottom = Math.max(bottom, w.top() + w.height());
                if (!characters(run.toString()).equals(own)) continue;
                double gap = Math.abs((top + bottom) / 2 - row);
                if (gap < bestGap) {
                    best = BoundingBox.of(left, top, right - left, bottom - top);
                    bestGap = gap;
                }
                break;
            }
        }
        return best;
    }

    /**
     * Task 0200 (design chat 4 Dec 04:24; LV-280 (3), v6d-09's card "Exp." date): the page's words in the box are only a
     * date ({@link #onlyADate}, or one with an ID card's field codes, {@link #dateWithFieldCode}), and either the item is
     * a card number (a date is never a card: 13 to 19 digits) or the date stands under its own rule-out label: an expiry
     * or issue word left of it on the page ({@link OcrLabelBinding#otherDateLabelLeftOf}) or in the model's own label
     * words ("Exp.", "4a ISS", "5 DD"; {@link OcrLabelBinding#namesAnotherDate}). Then the item is no finding, whatever
     * the reason code. Never for a date of birth (its own rules), a check line or a picture.
     */
    /** Task 0313 (b): the date role check is on ({@code securedoc.detection.date-role.enabled}, set at start). */
    private static volatile boolean dateRole;

    /** Task 0313 (b): switches the date role check (the detection service's wiring at start; tests set and reset it). */
    static void dateRole(boolean on) {
        dateRole = on;
    }

    /** {@code securedoc.detection.final-check-other-date.enabled}, default off: {@link #dateUnderAnotherDatesLabel}. */
    private static volatile boolean finalCheckOtherDate =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_OTHER_DATE_DEFAULT);

    /** Switches it (the detection service's wiring at start; tests set and reset it). */
    public static void finalCheckOtherDate(boolean on) {
        finalCheckOtherDate = on;
    }

    /**
     * The final check's picture date of birth that the page's own labels give another meaning ("Wire date" above it):
     * every date the finished page's words show in its box stands under the label of something else and none under a
     * birth label, as the own-label rule reads it at that date's own words ({@code OTHER_LABEL}), past the page's faint
     * marks ({@link #withoutFaintMarks}: a row of stamp ink between the label and the date hides no label). Such an item is no date
     * of birth and is not held. A date with no label at all, a box with no date in its words, or any date there under a
     * birth label, or a word with a digit in the box that is no whole date by itself ("March 14, 1979", a date OCR
     * split, a field code): false, and it is held as before (the final check is a safety net). Off: always false.
     */
    public static boolean dateUnderAnotherDatesLabel(EntityType type, BoundingBox box, PageText page, LocalDate today) {
        if (!finalCheckOtherDate || type != EntityType.DATE_OF_BIRTH || page == null || box == null) return false;
        PageWords asRead = PageWords.fromPageText(page);
        PageWords words = PageWords.fromPageText(withoutFaintMarks(page));
        boolean found = false;
        for (OcrLabelBinding.Word w : OcrLabelBinding.inReadingOrder(page, box)) {
            boolean digit = w.raw().chars().anyMatch(Character::isDigit);
            // A word with a digit that is no whole date by itself (a date of several words or split by OCR, a field
            // code) is not weighed here: the item stays held (fail closed).
            if (digit && !onlyADate(w.raw())) return false;
            if (!digit) continue;
            ValueShape shape = OwnLabelRule.shapeOf(type, w.raw(), today);
            ValuePlace place = ValuePlace.ofText(w.start(), w.end());
            // A birth label is looked for on the page as read, faint words included: a label OCR read faintly is
            // still the date's own (fail closed). The cleaned page only finds the label of something else.
            if (OwnLabelRule.evidence(type, shape, asRead, place, false).hasOwnLabel()) return false;
            com.securedoc.platform.application.detection.ownlabel.Evidence evidence =
                    OwnLabelRule.evidence(type, shape, words, place, false);
            if (evidence.hasOwnLabel() || !evidence.hasOtherLabel()) return false;
            found = true;
        }
        return found;
    }

    /** A word this flat (share of the page's height) is a speck or a ruling line read as a mark, not a word. */
    static final double FLAT_MARK = 0.002;

    /**
     * The page without its faint marks, for reading a date's label past them: a word with no digit that OCR read below
     * {@link OwnLabelRule#UNSURE_WORD_CONFIDENCE} or that is flatter than {@link #FLAT_MARK} (stamp ink, a table rule read
     * as "~", "_", "nn" between a label and its value). The text and every other word keep their places.
     */
    static PageText withoutFaintMarks(PageText page) {
        List<com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan> kept = new ArrayList<>();
        char[] text = page.text().toCharArray();
        for (var span : page.spans()) {
            boolean inText = span.startOffset() >= 0 && span.endOffset() <= text.length
                    && span.endOffset() > span.startOffset();
            String word = inText ? page.text().substring(span.startOffset(), span.endOffset()) : "";
            boolean faint = span.confidence() < OwnLabelRule.UNSURE_WORD_CONFIDENCE || span.height() < FLAT_MARK;
            if (inText && faint && word.chars().noneMatch(Character::isDigit)) {
                // Blanked where it stands, so no other word moves.
                java.util.Arrays.fill(text, span.startOffset(), span.endOffset(), ' ');
                continue;
            }
            kept.add(span);
        }
        return new PageText(page.pageNumber(), page.width(), page.height(), new String(text), kept,
                page.visualRegions(), page.source(), page.sourceConfidence());
    }

    /** W10 (ts1w-25): {@code securedoc.detection.card-digits-agree.enabled}, default off. */
    private static volatile boolean cardDigitsAgree;

    /** W10 (ts1w-25): switches it (the detection service's wiring at start; tests set and reset it). */
    static void cardDigitsAgree(boolean on) {
        cardDigitsAgree = on;
    }

    /**
     * W10 (ts1w-25's faxed ID and payment page, round 20261214-170208): OCR read the card's digits right but glued them to
     * the words beside them ("411111111111Expiry", "1111Name"), and the model read one digit wrong, so the card went to a
     * person (CHARACTERS_UNSURE). Held for CHARACTERS_UNSURE or SHAPE_NOT_VALID, a card is covered with no person when the
     * digits in its box, in order, are 13 to 19 digits with a valid check digit, and the model's own reading has as many
     * digits, at most one of them different: two readers agree, and the page's digits pass the card's check. Not for a
     * check line; any other reason (no label, another label) is unchanged.
     */
    static boolean cardDigitsAgree(EntityType type, Decision decision, BoundingBox box, PageText page, boolean checkLine,
                                   VisionPageResult.Item item) {
        if (!cardDigitsAgree || type != EntityType.CREDIT_CARD_NUMBER || checkLine || decision.reason() == null
                || !("CHARACTERS_UNSURE".equals(decision.reason()) || "SHAPE_NOT_VALID".equals(decision.reason()))
                || item == null || item.text() == null || page == null || box == null) return false;
        String inBox = OcrLabelBinding.textIn(page, box).text();
        if (inBox == null) return false;
        String boxDigits = inBox.replaceAll("\\D", "");
        String ownDigits = item.text().replaceAll("\\D", "");
        if (boxDigits.length() < 13 || boxDigits.length() > 19 || ownDigits.length() != boxDigits.length()
                || !CardCheck.passes(boxDigits)) return false;
        int different = 0;
        for (int i = 0; i < boxDigits.length(); i++) if (boxDigits.charAt(i) != ownDigits.charAt(i)) different++;
        return different <= 1;
    }

    /** W10 (ts1w-48): {@code securedoc.detection.masked-card-own-text.enabled}, default off. */
    private static volatile boolean maskedCardOwnText;

    /** W10 (ts1w-48): switches it (the detection service's wiring at start; tests set and reset it). */
    static void maskedCardOwnText(boolean on) {
        maskedCardOwnText = on;
    }

    /**
     * W10 (ts1w-48's WV disclosure, round 20261214-162642): the model read an already-masked card ("XXXX-XXXX-XXXX-" and
     * four digits, a value that stays as it is) but its box landed on other words (a sideways note's date and code), and
     * those words were judged as a card: no card's shape, so a person. A card item whose own reading is masked (at most 4
     * digits shown, the rest masked) is the masked card when the words in its box hold no valid card: nothing to cover.
     * Words in the box that are a valid card, or hold a card-length run of digits (a card with a digit misread), keep the
     * decision as before. Not for a check line.
     */
    static boolean maskedCardOwnText(EntityType type, BoundingBox box, PageText page, boolean checkLine, LocalDate today,
                                     VisionPageResult.Item item) {
        if (!maskedCardOwnText || type != EntityType.CREDIT_CARD_NUMBER || checkLine || item == null
                || item.text() == null || page == null || box == null) return false;
        if (OwnLabelRule.shapeOf(type, item.text(), today) != ValueShape.MASKED) return false;
        String words = OcrLabelBinding.textIn(page, box).text();
        // C's look (12:32): a card-length run in the box whose check fails may be a real card with one digit misread;
        // it stays held, as before.
        if (words != null && CARD_LENGTH_RUN.matcher(words).find()) return false;
        ValueShape inBox = OwnLabelRule.shapeOf(type, words, today);
        return inBox != ValueShape.VALID && inBox != ValueShape.STRONG;
    }

    /** A run of 13 to 19 digits, spaces and dashes allowed between them. */
    private static final java.util.regex.Pattern CARD_LENGTH_RUN =
            java.util.regex.Pattern.compile("(?<!\\d)(?:\\d[ -]?){12,18}\\d(?!\\d)");

    static boolean dateNotOfThisKind(EntityType type, BoundingBox box, PageText page, boolean checkLine,
                                     VisionPageResult.Item item) {
        // Task 0325 (b): a date of birth whose date stands elsewhere on the page under a label of something else.
        if (type == EntityType.DATE_OF_BIRTH && page != null && box != null && !checkLine
                && onlyADate(OcrLabelBinding.textIn(page, box).text())
                && com.securedoc.platform.application.detection.ownlabel.DateCopies.labelledOtherwiseElsewhere(
                PageWords.fromPageText(page), ValuePlace.ofBox(box.left(), box.top(), box.width(), box.height()))) {
            return true;
        }
        if (dateRole && page != null && box != null && !checkLine && SensitiveDataDetectionService.datedKind(type)
                && datedNotThisKind(type, box, page)) {
            return true;
        }
        if (page == null || box == null || checkLine || type == EntityType.DATE_OF_BIRTH || PICTURES.contains(type)) {
            return false;
        }
        String words = OcrLabelBinding.textIn(page, box).text();
        // (b), v6d-09's finished card form (the date's characters read as "~Toaer"): the model's own characters are a
        // date under its own rule-out label ("Exp."), and the page's words in the box hold no digit (B's MRZ guard,
        // design chat 03:22: a readable number there is still held).
        if (item != null && onlyADate(item.text()) && OcrLabelBinding.namesAnotherDate(item.labelWords())
                && words.chars().noneMatch(Character::isDigit)) {
            return true;
        }
        if (!onlyADate(words) && !dateWithFieldCode(words)) return false;
        return type == EntityType.CREDIT_CARD_NUMBER || OcrLabelBinding.otherDateLabelLeftOf(page, box)
                || (item != null && OcrLabelBinding.namesAnotherDate(item.labelWords()));
    }

    /**
     * Task 0313 (b) (the national ID card's "Válido hasta" date boxed as a licence number by the final check): the page's
     * words in the box are only a date, and either the item is a licence number (a date is never one,
     * {@code OwnLabelRule.fitsKind}) or a role label stands beside the date ({@link
     * com.securedoc.platform.application.detection.ownlabel.DateRole#hasRole}).
     */
    private static boolean datedNotThisKind(EntityType type, BoundingBox box, PageText page) {
        String words = OcrLabelBinding.textIn(page, box).text();
        if (!onlyADate(words) && !dateWithFieldCode(words)) return false;
        if (type == EntityType.DRIVERS_LICENSE_NUMBER) return true;
        return com.securedoc.platform.application.detection.ownlabel.DateRole.hasRole(PageWords.fromPageText(page),
                ValuePlace.ofBox(box.left(), box.top(), box.width(), box.height()));
    }

    /** Task 0200: a month and year ("08/29", "8/2029"). */
    private static final java.util.regex.Pattern MONTH_YEAR =
            java.util.regex.Pattern.compile("(0?[1-9]|1[0-2])[/.\\-](\\d{2}|\\d{4})");
    /** Task 0200: three groups of digits with date separators, read as a date by {@link ValueShapes#date}. */
    private static final java.util.regex.Pattern FULL_DATE =
            java.util.regex.Pattern.compile("\\d{1,4}[/.\\-]\\d{1,2}[/.\\-]\\d{1,4}");

    /** Task 0200: the text is one date and nothing else: a full date, or a month and year. */
    static boolean onlyADate(String text) {
        if (text == null) return false;
        String t = text.trim().replaceAll("[,;:]+$", "");
        if (t.isEmpty() || t.contains(" ")) return false;
        if (MONTH_YEAR.matcher(t).matches()) return true;
        return FULL_DATE.matcher(t).matches() && ValueShapes.date(t) != null;
    }

    /** Task 0195: the kinds whose value always holds a digit (not a date of birth, which can be written out, nor a picture). */
    private static final Set<EntityType> NOT_NUMBERS = java.util.EnumSet.of(EntityType.DATE_OF_BIRTH,
            EntityType.SIGNATURE, EntityType.FACE_PHOTO);

    /**
     * Task 0195 (real-21, real-05: an ID card's NAME row proposed as a licence number): both readers say the box holds no
     * number. The page's words in it have no digit, and the model's own characters for it have none. Then the item is
     * no value of a number kind and is dropped. Never on one reader alone: no words read, or no characters given, keep
     * the usual decision.
     */
    static boolean noNumberEither(EntityType type, BoundingBox box, PageText page, boolean checkLine,
                                  VisionPageResult.Item item) {
        if (item == null || item.text() == null || checkLine || page == null || NOT_NUMBERS.contains(type)) return false;
        if (item.text().chars().anyMatch(Character::isDigit)) return false;
        OcrLabelBinding.BoxText inside = OcrLabelBinding.textIn(page, box);
        if (inside.words() == 0 || inside.text().chars().anyMatch(Character::isDigit)) return false;
        dropped(type, page, "NO_NUMBER_EITHER_READER");
        return true;
    }

    /** Task 0204: a page that names itself Form W-2 (a wage and tax statement). */
    private static final java.util.regex.Pattern FORM_W2 = java.util.regex.Pattern.compile(
            "(?i)\\bform\\s*w-?2\\b|\\bwage\\s+and\\s+tax\\s+statement\\b");
    /** Task 0204: the model's label words for box 15 of a W-2, a box number before them allowed ("15 State ID"). */
    private static final java.util.regex.Pattern STATE_ID_LABEL = java.util.regex.Pattern.compile(
            "(?i)^\\s*(?:\\d{1,2}[a-z]?\\s+)?(?:employer[’']?s?\\s+)?state\\s+id"
                    + "(?:\\s*(?:number|no\\.?|#))?\\s*[:#.]?\\s*$");

    /**
     * Task 0204 (C's R3 from 0201; v6d-12 W-2 box 15): on a page that names itself Form W-2, "State ID" or "Employer's
     * state ID number" is the employer's state ID, never a driver's licence. A licence item is no finding when the
     * model's own label words are that label (a box number before them allowed), or the page's words "State ID" stand
     * just left of the box on its row. Only the licence kind: an SSN, an account or any other kind goes its usual way;
     * not on a check line.
     */
    static boolean stateIdOnFormW2(EntityType type, BoundingBox box, PageText page, boolean checkLine,
                                   VisionPageResult.Item item) {
        if (type != EntityType.DRIVERS_LICENSE_NUMBER || checkLine || page == null || page.text() == null) return false;
        if (!FORM_W2.matcher(page.text()).find()) return false;
        boolean modelLabel = item != null && item.labelWords() != null
                && STATE_ID_LABEL.matcher(item.labelWords()).matches();
        if (!modelLabel && !OcrLabelBinding.stateIdLabelLeftOf(page, box)) return false;
        dropped(type, page, "STATE_ID_ON_FORM_W2");
        return true;
    }

    /** Task 0202: a credit score's value, a run of exactly three digits. */
    private static final java.util.regex.Pattern THREE_DIGITS = java.util.regex.Pattern.compile("(?<!\\d)\\d{3}(?!\\d)");

    /**
     * Task 0202 (v6d-23 credit authorisation: "FICO 8" under "Model" proposed as a credit score): both readers say the
     * box holds no score. Neither the model's own characters nor the page's words in the box hold a three-digit number
     * from 300 to 850; then the item is no credit score and is dropped. Any such number in either reading keeps the usual
     * decision, and so do no words read or no characters given (never on one reader alone).
     */
    static boolean noScoreEither(EntityType type, BoundingBox box, PageText page, boolean checkLine,
                                 VisionPageResult.Item item) {
        if (type != EntityType.CREDIT_SCORE || item == null || item.text() == null || checkLine || page == null) {
            return false;
        }
        if (holdsAScore(item.text())) return false;
        OcrLabelBinding.BoxText inside = OcrLabelBinding.textIn(page, box);
        if (inside.words() == 0 || holdsAScore(inside.text())) return false;
        // Task 0208 (F2, A's 0207 audit): each word alone too. Words lying on top of each other (a row read twice) are
        // joined without a space ("742" with "7", "4", "2" over it), so the joined text can lose a score a word holds.
        if (OcrLabelBinding.inReadingOrder(page, box).stream().anyMatch(w -> holdsAScore(w.raw()))) return false;
        dropped(type, page, "NO_SCORE_EITHER_READER");
        return true;
    }

    /** Task 0202: the text holds a three-digit number from 300 to 850. */
    static boolean holdsAScore(String text) {
        java.util.regex.Matcher m = THREE_DIGITS.matcher(text);
        while (m.find()) {
            int value = Integer.parseInt(m.group());
            if (value >= 300 && value <= 850) return true;
        }
        return false;
    }

    /**
     * Task 0195 (real-13, real-05: an ID card's ADDR row proposed as a licence number): both readers name the same label
     * of something else. The model's own label words are the first words of the page's text in the box, and the
     * own-label rule, run on the model's own label and characters, drops the item (a weak shape under the label of
     * something else). A strong shape under another label goes to a person there ({@code OTHER_LABEL_CLAIMS}) and is never
     * dropped here; neither is an item without the model's words or with no words read in the box.
     */
    static boolean otherLabelEither(EntityType type, BoundingBox box, PageText page, boolean checkLine, LocalDate today,
                                    OwnLabelRule.LastFour lastFour, VisionPageResult.Item item) {
        if (item == null || item.text() == null || item.labelWords() == null || checkLine || page == null
                || PICTURES.contains(type)) {
            return false;
        }
        String label = characters(item.labelWords());
        if (label.isEmpty()) return false;
        List<OcrLabelBinding.Word> words = OcrLabelBinding.inReadingOrder(page, box);
        StringBuilder start = new StringBuilder();
        int after = 0;
        while (after < words.size() && start.length() < label.length()) start.append(characters(words.get(after++).raw()));
        if (!start.toString().equals(label) || after == words.size()) return false;
        String rest = String.join(" ", words.subList(after, words.size()).stream().map(OcrLabelBinding.Word::raw).toList());
        // Both readers: the model's characters and the page's own words after the label, each under that label.
        if (ownWords(type, item, today, lastFour).decision() != Outcome.Decision.DROP) return false;
        VisionPageResult.Item onPage = new VisionPageResult.Item(item.kind(), item.box(), item.checkLine(), rest,
                item.labelWords());
        if (ownWords(type, onPage, today, lastFour).decision() != Outcome.Decision.DROP) return false;
        dropped(type, page, "OTHER_LABEL_BOTH_READERS");
        return true;
    }

    /**
     * Task 0195 (v6d-23, v6d-26, v6b-26, v6b-16): the model's box beside the value it read. The box holds none of the
     * model's own characters, while on the box's row, within one box width of it, exactly one run of the page's words
     * holds exactly those characters. Null: no such run, or more than one. The item is then decided at that run, by the
     * page's own words as any box. The model's characters only find the place, they decide nothing.
     */
    static BoundingBox placedByOwnCharacters(VisionPageResult.Item item, BoundingBox box, PageText page) {
        if (item == null || item.text() == null || item.checkLine() || page == null || box == null) return null;
        String inBox = characters(OcrLabelBinding.textIn(page, box).text());
        List<String> tries = new ArrayList<>();
        tries.add(item.text());
        // "ending in 5130": the value from its first word with a digit; first, when the words before it are the ones
        // the box is on ("number ending in"), else after the whole reading ("November 25, 1953").
        String[] tokens = item.text().strip().split("\\s+");
        for (int i = 0; i < tokens.length; i++) {
            if (tokens[i].chars().anyMatch(Character::isDigit)) {
                if (i > 0) {
                    String value = String.join(" ", java.util.Arrays.copyOfRange(tokens, i, tokens.length));
                    String before = characters(String.join(" ", java.util.Arrays.copyOfRange(tokens, 0, i)));
                    tries.add(!before.isEmpty() && inBox.contains(before) ? 0 : 1, value);
                }
                break;
            }
        }
        List<OcrLabelBinding.Word> all = OcrLabelBinding.words(page);
        OcrLabelBinding.Word probe = new OcrLabelBinding.Word("", "", -1, -1, box.left(), box.top(), box.width(),
                box.height(), 0);
        List<OcrLabelBinding.Word> row = all.stream().filter(w -> OcrLabelBinding.sameRow(probe, w)
                        && w.left() >= box.left() - box.width() && w.right() <= box.left() + 2 * box.width())
                .sorted(java.util.Comparator.comparingDouble(OcrLabelBinding.Word::left)).toList();
        for (String wanted : tries) {
            String target = characters(wanted);
            if (target.length() < 3 || target.chars().noneMatch(Character::isDigit)) continue;
            if (inBox.contains(target)) return null; // the box is on the value already
            List<BoundingBox> runs = new ArrayList<>();
            for (int i = 0; i < row.size(); i++) {
                StringBuilder run = new StringBuilder();
                for (int j = i; j < row.size() && j < i + 6; j++) {
                    run.append(row.get(j).raw());
                    String got = characters(run.toString());
                    if (got.equals(target)) {
                        runs.add(box(row.get(i).left(), row.subList(i, j + 1).stream()
                                        .mapToDouble(OcrLabelBinding.Word::top).min().orElseThrow(),
                                row.get(j).right(), row.subList(i, j + 1).stream()
                                        .mapToDouble(w -> w.top() + w.height()).max().orElseThrow()));
                        break;
                    }
                    if (!target.startsWith(got)) break;
                }
            }
            if (runs.size() == 1) return widened(runs.get(0));
            if (runs.size() > 1) return null;
        }
        return null;
    }

    /**
     * Task 0184: the reasons the model's own reading of an item may settle: no label the page shows, unsure characters.
     * Task 0190: and SHAPE_NOT_VALID under the kind's own label when OCR misread one character ({@link #misreadOf}).
     */
    /**
     * Task 0229 (b) (design chat 5 Dec 19:04, the owner's v6e-16 leak): the page's words drop the item under the label of
     * something else ({@code OTHER_LABEL}), but the vision model's own label words are the kind's own label and, with its
     * characters, a valid value of the kind ({@link #ownWords} covers), and the page's characters in the box are the same
     * characters. Two readers name two labels: a person decides ({@code TWO_LABELS_CLAIM}, with the page's other label),
     * never dropped. Not where both readers drop it (0195), on a check line, for a picture, or for a date beside an issue
     * or expiry word (0147). Null: as before.
     */
    static Decision ownLabelOverAnother(EntityType type, BoundingBox box, PageText page, boolean checkLine, LocalDate today,
                                        OwnLabelRule.LastFour lastFour, VisionPageResult.Item item) {
        if (item == null || item.text() == null || item.labelWords() == null || page == null || checkLine
                || PICTURES.contains(type)) {
            return null;
        }
        if (type == EntityType.DATE_OF_BIRTH && OcrLabelBinding.otherDateLabelLeftOf(page, box)) return null;
        if (noNumberEither(type, box, page, checkLine, item) || noScoreEither(type, box, page, checkLine, item)
                || otherLabelEither(type, box, page, checkLine, today, lastFour, item)) {
            return null;
        }
        if (!ownWords(type, item, today, lastFour).covers()) return null;
        if (!sameCharacters(OcrLabelBinding.valueIn(page, box), item.text())) return null;
        PageWords words = PageWords.fromPageText(page);
        ValuePlace place = ValuePlace.ofBox(box.left(), box.top(), box.width(), box.height());
        if (!"OTHER_LABEL".equals(OwnLabelRule.proposalDropReason(type, words, place, today))) return null;
        com.securedoc.platform.application.detection.ownlabel.FoundLabel otherLabel =
                OwnLabelRule.otherLabel(type, words, place, today);
        if (otherLabel == null) return null;
        String other = otherLabel.words();
        // Task 0235 (2) (owner 5 Dec 23:16; v6e-22, an ID card's "5 DD" under "4d DL"): the page's other label is read
        // exactly, directly before the value on its own row, and the model's label words stand exactly on another row of
        // the page: the model took the next row's label (mixed two rows). The page's label stands: dropped, as before
        // 0229 (b). A caption the page misread (v6e-16) is not read exactly, and stays a person's.
        List<com.securedoc.platform.application.detection.ownlabel.PageWord> valueWords = words.wordsAt(place);
        // Task 0250 (design chat 6 Dec 04:42; v6e-09's sale date, B 04:21): another date's label read exactly, directly
        // before the value on its own row ("Sales Date"), and no date-of-birth label word on that row: a date of birth's
        // claim (the model's label from another row) is no claim. Dropped, as before 0229 (b).
        if (type == EntityType.DATE_OF_BIRTH && OwnLabelRule.namedOtherDateBefore(words, valueWords)) {
            if (DebugTrace.on()) {
                DebugTrace.record(page.pageNumber(), "vision.twoLabels.otherDate", DebugTrace.data("kind", type.name(),
                        "other", other, "own", item.labelWords()));
            }
            return null;
        }
        if (OwnLabelRule.labelBeforeOnRow(words, other, valueWords)
                && OwnLabelRule.labelOnAnotherRow(words, item.labelWords(), valueWords)) {
            if (DebugTrace.on()) {
                DebugTrace.record(page.pageNumber(), "vision.twoLabels.otherRow", DebugTrace.data("kind", type.name(),
                        "other", other, "own", item.labelWords()));
            }
            return null;
        }
        if (DebugTrace.on()) {
            DebugTrace.record(page.pageNumber(), "vision.twoLabels", DebugTrace.data("kind", type.name(), "other", other,
                    "own", item.labelWords()));
        }
        return new Decision(ReasonCode.TWO_LABELS_CLAIM.name(), other);
    }

    private static final Set<String> LIFTABLE = Set.of(ReasonCode.LABEL_NOT_RECOGNISED.name(),
            ReasonCode.CHARACTERS_UNSURE.name());

    /**
     * Task 0184 (E1 on the model's own words; design chat to confirm "lift only"): an item the page's words leave to a
     * person for want of a label or for unsure characters is covered when the model's own label words and characters,
     * read by the same own-label rule as any text (label lists, rule-outs, 0174's fit, the shape), give its own label and
     * a valid shape, and the page's characters inside the box are the same characters. A box with no value in it is never
     * lifted: the model's reading alone is not proof, and its box may sit on another field. Never
     * anything else: a covered or dropped item, another label's claim, a check line and a picture stay as they are, and
     * the model's own words never drop an item. Null: not lifted.
     */
    static Decision lifted(EntityType type, Decision onPage, BoundingBox box, PageText page, boolean checkLine,
                           LocalDate today, OwnLabelRule.LastFour lastFour, VisionPageResult.Item item) {
        // Task 0190 (v6d-06): the page shows the kind's own label beside the box, but OCR misread the value (a letter
        // where a digit is), so its words hold no valid shape. Lifted only on that misread, never on another reading.
        boolean misread = onPage != null && ReasonCode.SHAPE_NOT_VALID.name().equals(onPage.reason())
                && onPage.labelWords() != null;
        if (item == null || item.text() == null || item.labelWords() == null || onPage == null
                || onPage.reason() == null || !(LIFTABLE.contains(onPage.reason()) || misread) || checkLine
                || PICTURES.contains(type)) {
            return null;
        }
        Outcome own = ownWords(type, item, today, lastFour);
        if (!own.covers()) return null;
        // Task 0195: the page's value inside the box (its words with a digit, row by row, left to right), without a label
        // the box also holds ("DL 7084-55-0283") and in reading order on a sloping row (a W-2's SSN).
        String value = page == null ? "" : OcrLabelBinding.valueIn(page, box);
        if (misread) {
            // Task 0195 (real-05): the same characters with a stray mark beside them is a misread too.
            // Task 0211 (v6-13): a credit score one digit apart under its own label on the row.
            return misreadOf(value, item.text()) || sameCharacters(value, item.text())
                    || scoreOneDigitApart(type, page, box, value, item.text())
                    ? new Decision(null, own.labelWords()) : null;
        }
        if (!sameCharacters(value, item.text())) return null;
        return new Decision(null, own.labelWords());
    }

    /**
     * Task 0190: the page's characters are the model's but for one place where OCR read a letter or a mark and the model
     * a digit (same length, separators and case aside, O read as 0, I and l as 1). A digit that disagrees is never a
     * misread.
     */
    static boolean misreadOf(String onPage, String model) {
        String a = characters(onPage);
        String b = characters(model);
        if (a.length() + 1 == b.length() && a.length() >= 4) return twoDigitsReadAsOneLetter(a, b);
        if (a.length() != b.length() || a.length() < 4) return false;
        int differ = 0;
        for (int i = 0; i < a.length(); i++) {
            if (a.charAt(i) == b.charAt(i)) continue;
            if (Character.isDigit(a.charAt(i)) || !Character.isDigit(b.charAt(i)) || ++differ > 1) return false;
        }
        return differ == 1;
    }

    /**
     * Task 0243 (v6e-16): OCR read the model's "11" as one "H" (two strokes joined), and every other character is the
     * same: that one place is the misread. Any other letter, or "H" for other digits, is not.
     */
    private static boolean twoDigitsReadAsOneLetter(String onPage, String model) {
        int i = 0;
        while (i < onPage.length() && onPage.charAt(i) == model.charAt(i)) i++;
        return i < onPage.length() && onPage.charAt(i) == 'H' && model.startsWith("11", i)
                && onPage.substring(i + 1).equals(model.substring(i + 2));
    }

    /**
     * Task 0211 (v6-13, design chat 4 Dec 14:10): a credit score the model reads as three digits in 300-850 where OCR read
     * the same three places with at most one digit different (so no score), under the kind's own label on the box's row.
     * Credit score only; it decides who looks, never the cover.
     */
    static boolean scoreOneDigitApart(EntityType type, PageText page, BoundingBox box, String onPage, String model) {
        if (type != EntityType.CREDIT_SCORE || page == null || onPage == null || model == null) return false;
        String m = model.strip();
        String p = onPage.strip();
        if (!m.matches("\\d{3}") || !p.matches("\\d{3}")) return false;
        int score = Integer.parseInt(m);
        if (score < 300 || score > 850) return false;
        int differ = 0;
        for (int i = 0; i < 3; i++) {
            if (m.charAt(i) != p.charAt(i)) differ++;
        }
        return differ <= 1 && OcrLabelBinding.labelLeftOf(page, EntityType.CREDIT_SCORE, box);
    }

    /** Task 0194: a month/day/year date whose year may have an ID card's field code glued after it ("11/20/20244a"). */
    private static final java.util.regex.Pattern CARD_DATE = java.util.regex.Pattern.compile(
            "(?<!\\d)\\d{1,2}[/.\\-]\\d{1,2}[/.\\-](?:\\d{4}|\\d{2})(?=\\d{1,2}[A-Za-z]|[^\\d]|$)");
    /** Task 0194: an ID card's field code, alone or with its label glued ("4a", "4b", "5DD", "4aISS", "3"). */
    private static final java.util.regex.Pattern FIELD_CODE = java.util.regex.Pattern.compile("\\d{1,2}[A-Za-z]{0,4}");

    /**
     * Task 0194: the words are one date and, at most, ID card field codes and words with no digit; nothing else holds a
     * digit. "11/20/20244a", "4a 11/20/2024", "EXP 08/10/2032" are; "11/20/2024 123456" is not.
     */
    static boolean dateWithFieldCode(String text) {
        if (text == null) return false;
        java.util.regex.Matcher m = CARD_DATE.matcher(text);
        if (!m.find() || ValueShapes.date(m.group()) == null) return false;
        String rest = (text.substring(0, m.start()) + " " + text.substring(m.end())).strip();
        if (rest.isEmpty()) return true;
        for (String token : rest.split("\\s+")) {
            if (token.chars().anyMatch(Character::isDigit) && !FIELD_CODE.matcher(token).matches()) return false;
        }
        return true;
    }

    /** Task 0194: at most this many words of one row read as one value when the model's characters are looked for. */
    private static final int MAX_RUN_WORDS = 4;

    /**
     * Task 0194 (item 3, v6-19): the model boxed its own characters a row away from them (its box holds no word; the
     * "ending in 6571" last four boxed on the loan number below it). When the box holds no word and the model's own
     * characters are those of exactly one word, or run of words on one row, whose row overlaps the box's height or lies
     * next to it (at most one box height away) and whose place overlaps the box across, the box is moved onto those
     * words: the item is decided where its value is. Otherwise, and without the model's characters, the box stays.
     */
    static BoundingBox placedOnOwnCharacters(BoundingBox box, PageText page, VisionPageResult.Item item) {
        if (page == null || item == null || item.text() == null || item.checkLine()
                || characters(item.text()).length() < 4 || OcrLabelBinding.textIn(page, box).words() > 0) {
            return box;
        }
        BoundingBox found = ownCharactersNear(box, page, item);
        return found == null ? box : widened(found);
    }

    /**
     * Task 0198: the place of the model's own characters on the page: exactly one word, or run of up to {@link
     * #MAX_RUN_WORDS} words on one row, whose characters are the model's, lying across {@code box} and at most one box
     * height above or below it. Null when there is none or more than one.
     */
    static BoundingBox ownCharactersNear(BoundingBox box, PageText page, VisionPageResult.Item item) {
        List<OcrLabelBinding.Word> words = OcrLabelBinding.words(page);
        BoundingBox found = null;
        for (int i = 0; i < words.size(); i++) {
            StringBuilder run = new StringBuilder();
            OcrLabelBinding.Word first = words.get(i);
            // Task 0222: the run's box is the union of its words. Words come in text order, and a row read twice (task
            // 0099 adds the page's stored text after OCR's) can put a later word left of an earlier one: first.left to
            // last.right was then below zero wide, and the box stopped the document (LV-REV-006).
            double left = first.left(), top = first.top(), right = first.right(), bottom = first.top() + first.height();
            for (int j = i; j < Math.min(words.size(), i + MAX_RUN_WORDS); j++) {
                OcrLabelBinding.Word w = words.get(j);
                if (j > i && !OcrLabelBinding.sameRow(first, w)) break;
                run.append(w.raw());
                left = Math.min(left, w.left());
                top = Math.min(top, w.top());
                right = Math.max(right, w.right());
                bottom = Math.max(bottom, w.top() + w.height());
                if (!characters(run.toString()).equals(characters(item.text()))) continue;
                BoundingBox at = BoundingBox.of(left, top, right - left, bottom - top);
                if (!near(at, box)) continue;
                if (found != null) return null;
                found = at;
            }
        }
        return found;
    }

    /** Task 0198: the fewest characters of the model's own that a covered box is grown over (a credit score's 3). */
    static final int MIN_COVER_CHARACTERS = 3;

    /**
     * Task 0198 (design chat 4 Dec 04:24; the v6 leak, v6-16's credit score boxed half a row high): a covered item's box
     * takes in the whole of each value word it was decided on ({@link OcrLabelBinding#withValueWords}) and the model's own
     * characters (at least {@link #MIN_COVER_CHARACTERS}) where they stand once within one box height of it ({@link
     * #ownCharactersNear}). The box only grows: it never shrinks or moves. A check-line item keeps its box.
     */
    static BoundingBox coverWholeValue(BoundingBox box, PageText page, VisionPageResult.Item item) {
        if (page == null || box == null) return box;
        BoundingBox cover = OcrLabelBinding.withValueWords(page, box);
        if (item == null || item.text() == null || item.checkLine()
                || characters(item.text()).length() < MIN_COVER_CHARACTERS) {
            return cover;
        }
        BoundingBox own = ownCharactersNear(box, page, item);
        return own == null ? cover : union(cover, own);
    }

    private static BoundingBox union(BoundingBox a, BoundingBox b) {
        double left = Math.min(a.left(), b.left()), top = Math.min(a.top(), b.top());
        double right = Math.max(a.left() + a.width(), b.left() + b.width());
        double bottom = Math.max(a.top() + a.height(), b.top() + b.height());
        if (left == a.left() && top == a.top() && right == a.left() + a.width() && bottom == a.top() + a.height()) return a;
        return BoundingBox.of(left, top, right - left, bottom - top);
    }

    /** Task 0194: {@code at} overlaps {@code box} across and lies on its rows or at most one box height above or below. */
    private static boolean near(BoundingBox at, BoundingBox box) {
        boolean across = at.left() < box.left() + box.width() && box.left() < at.left() + at.width();
        double gap = Math.max(box.top() - (at.top() + at.height()), at.top() - (box.top() + box.height()));
        return across && gap <= box.height();
    }

    /** Task 0184: the model's label words and characters as one row of text, judged by the own-label rule. */
    static Outcome ownWords(EntityType type, VisionPageResult.Item item, LocalDate today, OwnLabelRule.LastFour lastFour) {
        String row = item.labelWords() + " " + item.text();
        return OwnLabelRule.evaluateProposal(type, PageWords.fromText(row),
                ValuePlace.ofText(row.length() - item.text().length(), row.length()), today, lastFour);
    }

    /**
     * Task 0225 (c): what a vision model read and the characters of a covered value share a run of
     * {@link #MIN_COVER_CHARACTERS} characters (separators and case aside): the model re-reported that covered value.
     */
    public static boolean sharesARunWith(String read, String covered) {
        return read != null && covered != null
                && sharesARun(characters(read), characters(covered), MIN_COVER_CHARACTERS);
    }

    /**
     * Task 0242 (design chat 6 Dec 01:35, guard 4): what the model read is the covered value: its text holds a real digit
     * (0225b: a word for a black bar is no value) and, look-alikes folded, has the same digits, at least {@link
     * #MIN_COVER_CHARACTERS}, as the covered characters ("08/12/1965" and "08-12-1965" alike).
     */
    public static boolean sameValueAs(String read, String covered) {
        if (read == null || covered == null || read.chars().noneMatch(c -> c >= '0' && c <= '9')) return false;
        String a = characters(read).replaceAll("\\D", "");
        String b = characters(covered).replaceAll("\\D", "");
        return a.length() >= MIN_COVER_CHARACTERS && a.equals(b);
    }

    /** Task 0184: the same characters, separators and case aside, O read as 0, I and l read as 1. */
    static boolean sameCharacters(String a, String b) {
        return !characters(a).isEmpty() && characters(a).equals(characters(b));
    }

    private static String characters(String s) {
        return LookAlikes.upperCased(s).replaceAll("[^0-9A-Z*]", "");
    }

    /**
     * Task 0193: the words are a machine-readable (MRZ) line or lines. An MRZ line is printed without spaces, so OCR reads
     * it as one long word: at least one word of 25 characters or more, and all the words together hold at least three
     * fillers ("<", or "«" as OCR reads it) and at most two marks other than letters, digits and fillers. OCR reads many
     * fillers as letters ("c", "e", "K"; v6d-08 kept 4 of its line's fillers), so the letters' case is not asked.
     */
    public static boolean mrzLine(String words) {
        if (words == null) return false;
        String joined = words.replaceAll("\\s", "");
        boolean longWord = java.util.Arrays.stream(words.split("\\s+")).anyMatch(w -> w.length() >= 25);
        return longWord && joined.replaceAll("[^<«]", "").length() >= 3
                && joined.replaceAll("[A-Za-z0-9<«]", "").length() <= 2;
    }

    /** Task 0199: the start of a passport's second machine-readable line: 9 number places, a check digit, a country. */
    private static final java.util.regex.Pattern MRZ_SECOND_LINE_START =
            java.util.regex.Pattern.compile("^[A-Z0-9<«]{9}\\d([A-Z<«]{1,3}|$)");

    /** Task 0199: the start of a passport's first machine-readable row: "P", a filler or a type letter, a country. */
    private static final java.util.regex.Pattern MRZ_FIRST_LINE_START =
            java.util.regex.Pattern.compile("^P[<«A-Z][A-Z]{3}");

    /**
     * Task 0199 (design chat 4 Dec 04:24, LV-280 (2)), made positional by task 0206 (design chat 4 Dec 12:50): with
     * passport numbers off, the only readable digits the finished page shows in {@code box} are a passport's number
     * field, the first ten places (number and check digit) of the machine-readable line's second row, under a first row
     * ("P", a filler or type letter, a country) that starts at the same left edge.
     * <p>The page's words may hold more than one reading of a row: before the finished file is kept, its hidden text
     * layer (one word per character) stands over the OCR words (benchmark 4 Dec, v6d-08). A reading is one line of the
     * page's text, so readings are never mixed; within one, a row's words are joined left to right, a word over one
     * already taken left out (OCR may split a row: v6-24, "508286797" "0USAMMEE" ...). The type is fixed-width: one place
     * is the widest machine-readable row read / 44, and a character of a row's word stands at its word's left edge plus
     * its places. A digit is the number field only as a word of a second row that starts as one (nine places, a check
     * digit, a country or its end) and within that row's first ten places. Any other digit of any reading whose centre
     * is in the box, the page's words unknown or no such rows: false (still held).
     */
    public static boolean onlyAPassportNumberField(PageText page, BoundingBox box) {
        if (page == null || box == null) return false;
        List<OcrLabelBinding.Word> words = OcrLabelBinding.words(page);
        List<MrzRow> rows = readingRows(page.text(), words);
        List<MrzRow> firstRows = rows.stream().filter(r -> MRZ_FIRST_LINE_START.matcher(r.joined()).find()).toList();
        List<MrzRow> secondRows = new ArrayList<>();
        double place = 0;
        for (MrzRow first : firstRows) {
            for (MrzRow second : rows) {
                if (second == first || !MRZ_SECOND_LINE_START.matcher(second.joined()).find()) continue;
                double rowPlace = Math.max(first.width(), second.width()) / MRZ_PLACES;
                // Rows stand about two places apart; a text layer's characters are lower than OCR's words.
                double height = Math.max(Math.max(first.height(), second.height()), rowPlace);
                if (second.top() <= first.top() || second.top() - first.top() > 3 * height
                        || Math.abs(second.left() - first.left()) > 2 * rowPlace) continue;
                if (!secondRows.contains(second)) secondRows.add(second);
                place = Math.max(place, rowPlace);
            }
        }
        if (secondRows.isEmpty() || place <= 0) return false;
        double boxRight = box.left() + box.width();
        boolean field = false;
        for (OcrLabelBinding.Word w : words) {
            String raw = w.raw();
            if (raw.isEmpty() || w.width() <= 0) continue;
            double centre = w.top() + w.height() / 2;
            if (centre < box.top() || centre > box.top() + box.height()) continue;
            if (w.left() > boxRight || w.left() + w.width() < box.left()) continue;
            MrzRow row = secondRows.stream().filter(r -> r.words().contains(w)).findFirst().orElse(null);
            double share = row == null ? w.width() / raw.length() : place;
            for (int i = 0; i < raw.length(); i++) {
                if (!Character.isDigit(raw.charAt(i))) continue;
                double c = w.left() + share * (i + 0.5);
                if (c < box.left() || c > boxRight) continue;
                if (row == null || c > row.left() + MRZ_NUMBER_FIELD * place) return false;
                field = true;
            }
        }
        return field;
    }

    /**
     * Task 0240 (P1, design chat 6 Dec 04:42; v6e-30, v6e-05): the model's characters are the start of a passport's second
     * machine-readable row, its number field and country, with or without the check digit between ("123456789USA"), and
     * a row of the page's words (one reading's row, joined left to right) starts with exactly those places. OCR reads the
     * row as one long word, so the characters stand inside it and were "nowhere": they are found. Where the box lies is
     * then decided as before (0199: only the number field's digits in the box). False for anything else.
     */
    public static boolean mrzSecondLineStartOn(VisionPageResult.Item item, PageText page) {
        if (page == null || item == null || item.text() == null || item.checkLine()) return false;
        String own = characters(item.text());
        if (own.length() < MIN_COVER_CHARACTERS) return false;
        for (MrzRow row : readingRows(page.text(), OcrLabelBinding.words(page))) {
            String joined = row.joined().replace('«', '<');
            java.util.regex.Matcher start = MRZ_SECOND_LINE_START.matcher(joined);
            if (!start.find() || joined.length() < 13) continue;
            String number = joined.substring(0, 9);
            String check = joined.substring(9, 10);
            String country = joined.substring(10).replaceFirst("[<0-9].*$", "");
            if (country.length() != 3) continue;
            if (own.equals(characters(number + check + country)) || own.equals(characters(number + country))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Task 0255 (P8, design chat 6 Dec 07:40; v6e-05's passport): the model's characters (at least six) are the start of
     * <b>one</b> word of a passport's second machine-readable row: a row that starts as one (number, check digit,
     * country) under a first row ("P", a filler or type letter, a country) starting at the same left edge, as 0199 finds
     * them. OCR reads a later part of the row (check digit, sex, expiry...) as one long word, and the model reports only
     * its start, so its characters were "nowhere": they are found. Where the box lies then decides as before (0199,
     * 0193/0197). False for anything else.
     */
    public static boolean mrzSecondRowWordStartOn(VisionPageResult.Item item, PageText page) {
        if (page == null || item == null || item.text() == null || item.checkLine()) return false;
        String own = characters(item.text());
        if (own.length() < 6) return false;
        List<MrzRow> rows = readingRows(page.text(), OcrLabelBinding.words(page));
        for (MrzRow first : rows) {
            if (!MRZ_FIRST_LINE_START.matcher(first.joined()).find()) continue;
            for (MrzRow second : rows) {
                if (second == first || !MRZ_SECOND_LINE_START.matcher(second.joined()).find()) continue;
                double rowPlace = Math.max(first.width(), second.width()) / MRZ_PLACES;
                double height = Math.max(Math.max(first.height(), second.height()), rowPlace);
                if (second.top() <= first.top() || second.top() - first.top() > 3 * height
                        || Math.abs(second.left() - first.left()) > 2 * rowPlace) continue;
                for (OcrLabelBinding.Word w : second.words()) {
                    if (characters(w.raw()).startsWith(own)) return true;
                }
            }
        }
        return false;
    }

    /** Task 0261: a passport's second MRZ row after the date of birth: its check digit, sex, expiry date, check digit. */
    private static final java.util.regex.Pattern MRZ_SECOND_ROW_TAIL =
            java.util.regex.Pattern.compile("[0-9][MFX<][0-9]{6}[0-9<]?");

    /**
     * Task 0261 (P11; v6e-05's passport, B's evening round): the model's characters are exactly the part of a passport's
     * second machine-readable row after the date of birth (the date's check digit, the sex, the expiry date and its check
     * digit) and start one word of that row ({@link #mrzSecondRowWordStartOn}). That part holds no number of a person:
     * with passport numbers off it is no value. The date of birth itself is not in it and is checked as a date of birth.
     * False for anything else.
     */
    public static boolean mrzSecondRowTail(VisionPageResult.Item item, PageText page) {
        if (item == null || item.text() == null || item.checkLine()) return false;
        String raw = item.text().toUpperCase(java.util.Locale.ROOT).replace('«', '<').replace(" ", "");
        return MRZ_SECOND_ROW_TAIL.matcher(raw).matches() && mrzSecondRowWordStartOn(item, page);
    }

    /** Task 0240: a passport-number shape: up to 9 characters, letters only in front (a licence may have them later). */
    private static final java.util.regex.Pattern PASSPORT_SHAPE =
            java.util.regex.Pattern.compile("[A-Z]{0,2}[0-9]{6,9}");

    /**
     * Task 0240 (P1, A 6 Dec 01:44, design chat 04:42; v6e-30's over-redaction): a GOVERNMENT_ID item (the model does not
     * tell a licence from a passport) is a passport number when all hold:
     * <ol>
     *   <li>the model's label words name a passport ("passport", within one letter, with "No."/"Number"/"#") and no
     *   other word;</li>
     *   <li>the page's own label for the box (the words left of it on its row, else the row directly above it,
     *   left-aligned: {@link OcrLabelBinding#labelAbove}) names a passport in the same way;</li>
     *   <li>the value (the model's characters, else the page's words in the box) has a passport's shape: 6 to 9
     *   characters, at most two letters, in front;</li>
     *   <li>no licence label word stands on the box's row or the label's row.</li>
     * </ol>
     * Anything else: false (a licence, as before; a person decides).
     */
    public static boolean passportByLabel(VisionPageResult.Item item, BoundingBox box, PageText page) {
        if (item == null || box == null || page == null || item.kind() != VisionPageResult.Kind.GOVERNMENT_ID) return false;
        if (!OcrLabelBinding.namesOnlyAPassport(item.labelWords())) return false;
        String value = item.text();
        if (value == null || value.chars().noneMatch(Character::isDigit)) value = OcrLabelBinding.textIn(page, box).text();
        if (value == null) return false;
        String compact = value.toUpperCase(java.util.Locale.ROOT).replaceAll("[\\s\\-]", "");
        if (compact.length() > 9 || !PASSPORT_SHAPE.matcher(compact).matches()) return false;
        return OcrLabelBinding.passportLabelFor(page, box);
    }

    /** Task 0206: places of a passport's machine-readable row (TD3), and of its number field with the check digit. */
    private static final int MRZ_PLACES = 44;
    private static final int MRZ_NUMBER_FIELD = 10;

    /** Task 0206: one reading's row: its words left to right (none over another), and what they read joined. */
    private record MrzRow(List<OcrLabelBinding.Word> words, String joined) {
        double left() {
            return words.get(0).left();
        }

        double width() {
            return words.stream().mapToDouble(w -> w.left() + w.width()).max().orElse(left()) - left();
        }

        double top() {
            return words.get(0).top();
        }

        double height() {
            return words.stream().mapToDouble(OcrLabelBinding.Word::height).max().orElse(0);
        }
    }

    /**
     * Task 0206: the rows of each reading. A reading is one line of the page's text (the OCR's lines, and each line of a
     * hidden text layer added after them); its words are put in rows on the page, each row left to right, and a word
     * that stands over more than half of one already taken (the same characters read again) is left out.
     */
    private static List<MrzRow> readingRows(String text, List<OcrLabelBinding.Word> words) {
        java.util.Map<Integer, List<OcrLabelBinding.Word>> byLine = new java.util.TreeMap<>();
        for (OcrLabelBinding.Word w : words) {
            if (w.raw().isEmpty() || w.width() <= 0) continue;
            int line = 0;
            for (int i = text.indexOf('\n'); i >= 0 && i < w.start(); i = text.indexOf('\n', i + 1)) line++;
            byLine.computeIfAbsent(line, k -> new ArrayList<>()).add(w);
        }
        List<MrzRow> rows = new ArrayList<>();
        for (List<OcrLabelBinding.Word> line : byLine.values()) {
            List<List<OcrLabelBinding.Word>> lineRows = new ArrayList<>();
            for (OcrLabelBinding.Word w : line.stream()
                    .sorted(java.util.Comparator.comparingDouble(OcrLabelBinding.Word::left)).toList()) {
                List<OcrLabelBinding.Word> row = lineRows.stream()
                        .filter(r -> OcrLabelBinding.sameRow(r.get(0), w)).findFirst().orElse(null);
                if (row == null) {
                    lineRows.add(new ArrayList<>(List.of(w)));
                } else if (row.stream().noneMatch(t -> overlap(t, w) > 0.5 * Math.min(t.width(), w.width()))) {
                    row.add(w);
                }
            }
            for (List<OcrLabelBinding.Word> row : lineRows) {
                rows.add(new MrzRow(List.copyOf(row), row.stream().map(OcrLabelBinding.Word::raw)
                        .collect(java.util.stream.Collectors.joining())));
            }
        }
        return rows;
    }

    private static double overlap(OcrLabelBinding.Word a, OcrLabelBinding.Word b) {
        return Math.min(a.left() + a.width(), b.left() + b.width()) - Math.max(a.left(), b.left());
    }

    private static Decision decided(EntityType type, BoundingBox box, PageText page, boolean checkLine, LocalDate today,
                                    OwnLabelRule.LastFour lastFour, VisionPageResult.Item item) {
        if (PICTURES.contains(type)) return new Decision(ReasonCode.NO_OWN_LABEL.name(), null);
        if (page == null) return new Decision(ReasonCode.CHARACTERS_UNSURE.name(), null);
        OcrLabelBinding.BoxText inside = OcrLabelBinding.textIn(page, box);
        // Task 0235 (4) (owner 5 Dec 23:16; v6e-30): a machine-readable line is never a cheque's line. A check-line item
        // whose row on the page is an MRZ line (the box may hold only part of it, read by OCR as one long word) is the MRZ
        // reader's, as in 0193 item 1; the row's date of birth and passport number get their own boxes there.
        if (checkLine && type != EntityType.DATE_OF_BIRTH && type != EntityType.PASSPORT_NUMBER
                && mrzLine(OcrLabelBinding.rowThrough(page, box))) {
            dropped(type, page, "MRZ_LINE");
            return null;
        }
        if (inside.words() == 0) return new Decision(ReasonCode.CHARACTERS_UNSURE.name(), null);
        // Task 0193 item 1: a passport's machine-readable line is the MRZ reader's (its date of birth and number with their
        // own characters' boxes). An item of any other kind there, boxed over the whole line, is not that kind.
        if (type != EntityType.DATE_OF_BIRTH && type != EntityType.PASSPORT_NUMBER && mrzLine(inside.text())) {
            dropped(type, page, "MRZ_LINE");
            return null;
        }
        if (type == EntityType.DATE_OF_BIRTH) {
            // Task 0147 (D13): a future date, or one an expiry or issue word stands beside, is never a date of birth.
            LocalDate date = ValueShapes.date(inside.text());
            if ((date != null && date.isAfter(today)) || OcrLabelBinding.otherDateLabelLeftOf(page, box)) return null;
        }
        // Task 0168 part 3 (owner 2 Dec 07:51): the model's box is a proposal, never dropped for want of a label the rules
        // know (an ID card's "DOB", a table's "Score" that OCR did not read): a person, LABEL_NOT_RECOGNISED.
        Outcome outcome = OwnLabelRule.evaluateProposal(type, PageWords.fromPageText(page),
                ValuePlace.ofBox(box.left(), box.top(), box.width(), box.height()), today, lastFour);
        // Task 0178 (E2): on the check line (MICR) the field's place is the label: a box whose words, read clearly, hold
        // its kind's value (an ABA-valid routing number, an account-length number) is covered, whatever a caption above
        // the line says. Unsure characters, a masked value or a date still go their usual way.
        if (checkLine && outcome.reason() != ReasonCode.CHARACTERS_UNSURE && ValueShapes.date(inside.text()) == null
                && OwnLabelRule.shapeOf(type, inside.text(), today) != ValueShape.MASKED
                && MicrLine.holds(type, inside.text())) {
            return new Decision(null, MicrLine.LABEL_WORDS);
        }
        if (outcome.covers()) return new Decision(null, outcome.labelWords());
        if (outcome.forAPerson()) {
            // Task 0172: kept for want of a label (a valid shape) or for unsure characters, with no label of its own.
            boolean unlabelled = outcome.reason() == ReasonCode.LABEL_NOT_RECOGNISED
                    || outcome.reason() == ReasonCode.CHARACTERS_UNSURE && outcome.labelWords() == null;
            if (unlabelled) {
                // A date is a reading of another kind however unsure OCR is of it (audit bug 7, 0161 M20).
                if (type != EntityType.DATE_OF_BIRTH && ValueShapes.date(inside.text()) != null) {
                    dropped(type, page, "DATE_OF_OTHER_KIND");
                    return null;
                }
            }
            // Task 0194 (item 2): an ID card's issue or expiry date with its field code beside it ("4a 11/20/2024", read
            // glued as "11/20/20244a") is a date, not a number of another kind, with no label of the kind or under the
            // label of something else.
            boolean noOwnLabel = unlabelled || outcome.reason() == ReasonCode.OTHER_LABEL_CLAIMS;
            if (noOwnLabel && type != EntityType.DATE_OF_BIRTH && dateWithFieldCode(inside.text())) {
                dropped(type, page, "DATE_OF_OTHER_KIND");
                return null;
            }
            // The check line (MICR) has no label by nature: a box that holds no value of its kind goes to a person.
            if (checkLine && unlabelled) return new Decision(ReasonCode.NO_OWN_LABEL.name(), null);
            // Words with no digit at all are not a misread value: the box is on something else.
            ReasonCode reason = outcome.reason() == ReasonCode.SHAPE_NOT_VALID && !inside.text().matches("(?s).*\\d.*")
                    ? ReasonCode.BOX_WORDS_NOT_KIND : outcome.reason();
            return new Decision(reason.name(), outcome.labelWords());
        }
        // Dropped: a masked value, a weak shape under the label of something else (labels of something else win), or
        // (task 0172, D1) neither its own label nor a valid shape, read clearly.
        if (checkLine && OwnLabelRule.shapeOf(type, inside.text(), today) != ValueShape.MASKED) {
            return new Decision(ReasonCode.NO_OWN_LABEL.name(), null);
        }
        String dropReason = OwnLabelRule.proposalDropReason(type, PageWords.fromPageText(page),
                ValuePlace.ofBox(box.left(), box.top(), box.width(), box.height()), today);
        if (ReasonCode.SHAPE_NOT_VALID.name().equals(dropReason)) {
            Decision byChecksum = byChecksum(type, inside.text(), item);
            if (byChecksum != null) return byChecksum;
            // An ID number of a format the shape rules don't know, read alike by the model and in its box: a person's.
            if (item != null && IdTwoReaders.agree(type, item.text(), inside.text())) {
                log.info("ID_TWO_READERS kind={} page={}", type, page.pageNumber());
                DebugTrace.record(page.pageNumber(), "vision.idTwoReaders", DebugTrace.data("kind", type.name()));
                return new Decision(ReasonCode.SHAPE_NOT_VALID.name(), null);
            }
            if (lookAlikeDigits(type, page, box, item, today, lastFour)) {
                log.info("LOOK_ALIKE_DIGITS kind={} page={}", type, page.pageNumber());
                DebugTrace.record(page.pageNumber(), "vision.lookAlikeDigits", DebugTrace.data("kind", type.name()));
                return new Decision(ReasonCode.CHARACTERS_UNSURE.name(), null);
            }
        }
        dropped(type, page, dropReason);
        return null;
    }

    /** Task 0344: card and routing numbers proven by their checksum in the model's reading ({@link #byChecksum}). */
    private static volatile boolean checksumRun;

    /** Task 0344: switches it ({@code securedoc.detection.checksum-run.enabled}, set at start; tests set and reset it). */
    static void checksumRun(boolean on) {
        checksumRun = on;
    }

    /**
     * Task 0344: the shortest run of characters the page's words and the model's reading must share, never counting a
     * run that is only a repeated group ({@link #repeatedGroup}; C's review 13 Dec, item 7). Still 4: v6e-16's real page
     * shares 4 with the model, so 6 would miss the bar the PoC passed (A, QUEUE-A 13 Dec).
     */
    static final int SHARED_RUN = 4;

    /** Task 0344: the longest group whose repeats alone never count as a shared run ("1111", "0000", "1212", "12341234"). */
    static final int REPEATED_GROUP = 4;

    /**
     * Task 0344 (design chat 12 Dec 15:02, PoC 16:54 passed its bar; v6e-16, OCR read a card's "6011" as "GON"): a card or
     * routing number the page's words would drop for an invalid shape is kept when the model's own characters pass the
     * kind's checksum (Luhn, 13 to 19 digits; ABA, 9 digits) and share a run of at least {@value #SHARED_RUN} characters
     * with the page's words in the box (the model read this value, not another). With an own label (in the model's label
     * words or among the box's words, "(Credit Card #)" after the value counts) it is covered; without one a person
     * decides ({@code STRONG_SHAPE_NO_LABEL}, which the clerk may settle). Anything else stays dropped. A value another
     * reader covers at that place stays covered by it ({@link #merge}: the covered placement wins). Null: dropped.
     */
    static Decision byChecksum(EntityType type, String inBox, VisionPageResult.Item item) {
        if (!checksumRun || item == null || item.text() == null || inBox == null) return null;
        if (type != EntityType.CREDIT_CARD_NUMBER && type != EntityType.BANK_ROUTING_NUMBER) return null;
        String digits = item.text().replaceAll("\\D", "");
        boolean valid = type == EntityType.CREDIT_CARD_NUMBER
                ? digits.length() >= 13 && digits.length() <= 19 && CardCheck.passes(digits)
                : digits.length() == 9 && OwnLabelRule.aba(digits);
        if (!valid || sharedRun(inBox, item.text()) < SHARED_RUN) return null;
        String label = OcrLabelBinding.ownLabelIn(type, item.labelWords());
        if (label == null) label = OcrLabelBinding.ownLabelIn(type, inBox);
        log.info("CHECKSUM_RUN kind={} label={}", type, label != null);
        return label != null ? new Decision(null, label)
                : new Decision(ReasonCode.STRONG_SHAPE_NO_LABEL.name(), null);
    }

    /**
     * Task 0344: the longest run of characters two readings share, letters OCR takes for digits read as those digits. A
     * run that is only a repeated group of up to {@value #REPEATED_GROUP} characters ("1111 1111", "0000") says nothing
     * about which value the model read, so it counts 0 (C's review 13 Dec, item 7). Every maximal shared run is looked
     * at from each start; a run's prefix of a repeated group is a repeated group too, so the full run decides.
     */
    static int sharedRun(String a, String b) {
        String x = runCharacters(a);
        String y = runCharacters(b);
        int best = 0;
        for (int i = 0; i < x.length(); i++) {
            for (int j = 0; j < y.length(); j++) {
                int n = 0;
                while (i + n < x.length() && j + n < y.length() && x.charAt(i + n) == y.charAt(j + n)) n++;
                if (n > best && !repeatedGroup(x.substring(i, i + n))) best = n;
            }
        }
        return best;
    }

    /** Task 0344: the run is one group of up to {@value #REPEATED_GROUP} characters repeated ("1111", "121212"). */
    static boolean repeatedGroup(String run) {
        for (int g = 1; g <= REPEATED_GROUP && g < run.length(); g++) {
            boolean repeats = true;
            for (int k = g; k < run.length() && repeats; k++) repeats = run.charAt(k) == run.charAt(k - g);
            if (repeats) return true;
        }
        return run.length() <= 1;
    }

    private static String runCharacters(String text) {
        return LookAlikes.upperCased(text).replaceAll("[^A-Z0-9]", "");
    }

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(VisionFindings.class);

    /** Task 0172: a vision proposal the rule dropped, with why (codes only, never a value). */
    private static void dropped(EntityType type, PageText page, String reason) {
        com.securedoc.platform.application.find.FindLog.dropReason(reason);
        log.info("PROPOSAL_DROPPED path=VISION kind={} page={} reason={}", type, page.pageNumber(), reason);
        DebugTrace.record(page.pageNumber(), "vision.dropped",
                DebugTrace.data("kind", type.name(), "dropReason", reason));
    }

    /**
     * Task 0100 (R4): a page the text reader could not read (not blank). What the vision model said of it stays, and a
     * person still checks the whole page: its reading can't be trusted, so it is never delivered on the model's word.
     */
    public static Candidate untrusted(int page, List<AiModel> models) {
        return unread(page, "TEXT_NOT_READABLE", models);
    }

    // Task 0163 (D5, owner 1 Dec 12:53): the "SSN and date of birth come together" page check (GROUP_INCOMPLETE, tasks
    // 0103 and 0131) is gone: it held a page on a guess about what it should hold. Rows saved with it stay readable.

    /** A page for a person: it has no place, so it can never be redacted or delivered without a decision. */
    private static Candidate unread(int page, String why, List<AiModel> models) {
        return new Candidate(EntityType.UNREAD_PAGE, FindingLocation.unlocated(page), 0.0,
                new DetectorSource("vision-page-check", why), FindingOrigin.of(DetectionPath.PAGE_CHECK, models),
                FindingPlacement.forPerson(Reader.PAGE_CHECK, Method.CHECK, How.PAGE, why == null ? "PAGE_CHECK" : why));
    }

    /** The entity's kind for what the model named; null when the entity does not redact it. */
    public static EntityType type(VisionPageResult.Kind kind, Set<EntityType> enabled) {
        return switch (kind) {
            // The model does not tell an ITIN from an SSN.
            case SSN -> first(enabled, EntityType.SSN, EntityType.ITIN);
            case DATE_OF_BIRTH -> first(enabled, EntityType.DATE_OF_BIRTH);
            case CREDIT_CARD_NUMBER -> first(enabled, EntityType.CREDIT_CARD_NUMBER);
            case CREDIT_SCORE -> first(enabled, EntityType.CREDIT_SCORE);
            case BANK_ACCOUNT -> first(enabled, EntityType.BANK_ACCOUNT_NUMBER);
            case ROUTING_NUMBER -> first(enabled, EntityType.BANK_ROUTING_NUMBER);
            // One kind for both: the model does not tell them apart.
            case GOVERNMENT_ID -> first(enabled, EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER);
            // Signatures and face photos are no kind of the kinds list: the model still names them, nothing is found.
            case SIGNATURE, FACE_PHOTO -> null;
            case CVV -> first(enabled, EntityType.CVV);
        };
    }

    /**
     * Task 0188 (owner 3 Dec 15:25): the entity's kind for an item, by the value its box holds (the page's words in the
     * box, else the model's own characters): a 9xx value is an ITIN, never an SSN or another ID's kind ({@link
     * OwnLabelRule#kindOfValue}), and follows only the ITIN switch (off: no finding); nine digits of another area in an
     * SSN item are an SSN, never an ITIN stand-in (SSN off: no finding). Otherwise {@link #type}. A 9xx value that only
     * the model read, where the page shows it with look-alike marks in its digit places, is as unsure in its kind as in
     * that digit: with the ITIN switch off it keeps the model's kind, for a person to decide.
     */
    static EntityType typeOf(VisionPageResult.Item item, BoundingBox box, PageText page, Set<EntityType> enabled) {
        String value = boxValue(item, box, page);
        EntityType named = type(item.kind(), java.util.EnumSet.allOf(EntityType.class));
        if (value == null || named == null) return type(item.kind(), enabled);
        if (itinByValue(item, box, page)) {
            if (enabled.contains(EntityType.ITIN)) return EntityType.ITIN;
            // Where look-alike marks decide the reading, the kind is as unsure as the digit: never no finding.
            if (!lookAlikeRead(item, box, page)) return null;
        }
        String digits = value.replaceAll("\\D", "");
        if (named == EntityType.SSN && digits.length() == 9 && digits.charAt(0) != '9') {
            return enabled.contains(EntityType.SSN) ? EntityType.SSN : null;
        }
        return type(item.kind(), enabled);
    }

    /** Task 0188: the item's value is a 9xx number ({@link OwnLabelRule#kindOfValue}): an ITIN. */
    static boolean itinByValue(VisionPageResult.Item item, BoundingBox box, PageText page) {
        String value = boxValue(item, box, page);
        EntityType named = type(item.kind(), java.util.EnumSet.allOf(EntityType.class));
        return value != null && named != null && OwnLabelRule.kindOfValue(named, value) == EntityType.ITIN;
    }

    /** The page's words in the box when they hold a digit, else the model's own characters (null: none). */
    private static String boxValue(VisionPageResult.Item item, BoundingBox box, PageText page) {
        String inside = page == null ? null : OcrLabelBinding.textIn(page, box).text();
        // The page's value read worse than the model's (look-alike marks in its digit places) does not name the kind:
        // the model's reading does, so a 9xx number OCR read as "$87-..." is taken for the ITIN it reads as.
        if (lookAlikeRead(item, box, page)) return item.text();
        return inside != null && inside.chars().anyMatch(Character::isDigit) ? inside : item.text();
    }

    /**
     * Task 0163 (audit bug 3, 0160 V14): the entity's kind stands in for the model's own, which the entity turned off (an
     * SSN taken as an ITIN, a licence as a passport). The model can't tell them apart, so a person decides.
     */
    public static boolean stoodIn(VisionPageResult.Kind kind, EntityType type) {
        return (kind == VisionPageResult.Kind.SSN && type == EntityType.ITIN)
                || (kind == VisionPageResult.Kind.GOVERNMENT_ID && type == EntityType.PASSPORT_NUMBER);
    }

    private static EntityType first(Set<EntityType> enabled, EntityType... types) {
        for (EntityType type : types) if (enabled.contains(type)) return type;
        return null;
    }

    /** A box smaller than a character or larger than a quarter of the page. */
    static final double MIN_SIDE = 0.002;
    static final double MAX_AREA = 0.25;
    static final String IMPLAUSIBLE_BOX = "MODEL_BOX_IMPLAUSIBLE";

    /**
     * Task 0105, step 2a: the model's box is its place when it lies on the page (it is kept on it) and has a size a value
     * can have. Otherwise it is still covered, and a person checks it, with the reason.
     */
    static FindingPlacement modelBox(BoundingBox box, boolean checkLine) {
        Method method = checkLine ? Method.PATTERN : Method.AI_MODEL;
        boolean plausible = box.width() >= MIN_SIDE && box.height() >= MIN_SIDE && box.width() * box.height() <= MAX_AREA;
        return plausible ? FindingPlacement.automatic(Reader.VISION, method, How.MODEL_BOX)
                : FindingPlacement.forPerson(Reader.VISION, method, How.MODEL_BOX, IMPLAUSIBLE_BOX);
    }

    /**
     * Task 0199 (design chat 4 Dec 04:24, v6b-29): {@link #widened}, except that the margin above and below never reaches
     * into a word on another row that holds a digit and is not the model's own characters (the employer's EIN under a
     * skewed SSN row). A word whose centre lies in the model's own box is on its rows and is never cut: the model's own box
     * is always kept, only the margin stops short. Without the page's words: {@link #widened} as before.
     */
    static BoundingBox widenedOffOtherRows(BoundingBox model, PageText page, String ownText) {
        BoundingBox wide = widened(model);
        if (page == null) return wide;
        double top = wide.top();
        double bottom = wide.top() + wide.height();
        double modelTop = model.top();
        double modelBottom = model.top() + model.height();
        String own = ownText == null ? "" : characters(ownText);
        for (OcrLabelBinding.Word w : OcrLabelBinding.words(page)) {
            if (w.raw().chars().noneMatch(Character::isDigit)) continue;
            boolean across = w.left() < wide.left() + wide.width() && wide.left() < w.right();
            double centre = w.top() + w.height() / 2;
            if (!across || (centre >= modelTop && centre <= modelBottom)) continue;
            String chars = characters(w.raw());
            if (!own.isEmpty() && !chars.isEmpty() && own.contains(chars)) continue;
            if (centre > modelBottom) bottom = Math.min(bottom, Math.max(modelBottom, w.top()));
            else top = Math.max(top, Math.min(modelTop, w.top() + w.height()));
        }
        return box(wide.left(), top, wide.left() + wide.width(), bottom);
    }

    /** The model's box as {@link #decideModelBox} reads it: grown by {@link #MARGIN} on every side (task 0205: R2, R4). */
    public static BoundingBox widened(BoundingBox b) {
        return box(b.left() - MARGIN, b.top() - MARGIN, b.left() + b.width() + MARGIN, b.top() + b.height() + MARGIN);
    }

    /** The box between two corners, kept on the page. */
    static BoundingBox box(double left, double top, double right, double bottom) {
        double l = Math.max(0, left);
        double t = Math.max(0, top);
        double width = Math.min(1, right) - l;
        double height = Math.min(1, bottom) - t;
        // Rounding must not push the box over the page edge.
        while (l + width > 1.0) width = Math.nextDown(width);
        while (t + height > 1.0) height = Math.nextDown(height);
        return BoundingBox.of(l, t, width, height);
    }

    /** {@code text} first and in its order; a finding at the place of an earlier one is merged into it. */
    static List<Candidate> merge(List<Candidate> text, List<Candidate> others) {
        return merge(text, others, Map.of());
    }

    /**
     * As {@link #merge(List, List)}, with the pages' words (task 0238): a merged cover's margin stops short of another
     * row's word ({@link #inReaderWordsBand(BoundingBox, Candidate, Candidate, PageText)}).
     */
    static List<Candidate> merge(List<Candidate> text, List<Candidate> others, Map<Integer, PageText> pages) {
        List<Candidate> merged = new ArrayList<>(text);
        for (Candidate other : others) {
            int best = -1;
            double bestScore = 0;
            for (int i = 0; i < merged.size(); i++) {
                double score = samePlace(merged.get(i), other);
                if (score > bestScore) {
                    bestScore = score;
                    best = i;
                }
            }
            if (best < 0) merged.add(other);
            else merged.set(best, union(merged.get(best), other,
                    pages == null ? null : pages.get(other.location().pageNumber())));
        }
        return merged;
    }

    /** 0 when the two are not at one place. */
    private static double samePlace(Candidate a, Candidate b) {
        // Task 0072: a person may dismiss a name; a value of another kind at its place stays a finding of its own.
        if (a.type() != b.type() && (a.type() == EntityType.PERSON_NAME || b.type() == EntityType.PERSON_NAME)) return 0;
        BoundingBox x = a.location().boundingBox();
        BoundingBox y = b.location().boundingBox();
        if (a.location().pageNumber() != b.location().pageNumber() || x == null || y == null) return 0;
        double areaX = x.width() * x.height();
        double areaY = y.width() * y.height();
        double smaller = Math.min(areaX, areaY);
        double larger = Math.max(areaX, areaY);
        double shared = shared(x, y);
        double iou = shared / (areaX + areaY - shared);
        // Task 0178 (item 2): another kind's box that lies on a value the MICR line placed is that value.
        if (a.type() != b.type() && micrJoins(a, b)) return 1 + iou;
        if (a.type() == b.type() || sameFamily(a.type(), b.type())) {
            if (shared / smaller >= SAME_KIND_OVERLAP && larger <= MAX_AREA_RATIO * smaller) return 1 + iou;
            // Task 0131 (D8, owner decision 3): the same value on the same row, one box around the other however
            // much larger, is one value: one finding.
            return sameValueOnRow(x, y, shared, smaller) ? 1 + iou : 0;
        }
        return iou >= OTHER_KIND_IOU ? iou : 0;
    }

    /** Task 0178: the share of another reading's box that must lie on the MICR value for it to be that value. */
    private static final double ON_MICR_VALUE = 0.6;

    /**
     * Task 0178: one of the two is a value the MICR line placed and the other's box lies on it: its centre on the MICR
     * value and at least {@value #ON_MICR_VALUE} of it there (the model's box often starts on the line's symbols). A box
     * reaching well past the MICR value (over the routing and the account number together) is not this value and stays
     * apart.
     */
    private static boolean micrJoins(Candidate a, Candidate b) {
        if (MicrLine.placed(a) == MicrLine.placed(b)) return false;
        Candidate other = MicrLine.placed(a) ? b : a;
        BoundingBox micrBox = (other == a ? b : a).location().boundingBox();
        BoundingBox box = other.location().boundingBox();
        double area = box.width() * box.height();
        double cx = box.left() + box.width() / 2;
        double cy = box.top() + box.height() / 2;
        boolean centreOn = cx >= micrBox.left() && cx <= micrBox.left() + micrBox.width()
                && cy >= micrBox.top() && cy <= micrBox.top() + micrBox.height();
        return area > 0 && centreOn && shared(micrBox, box) / area >= ON_MICR_VALUE;
    }

    /** Most of the smaller box lies in the larger, and the larger is one row high (at most a few times the smaller). */
    private static boolean sameValueOnRow(BoundingBox x, BoundingBox y, double shared, double smaller) {
        BoundingBox small = x.width() * x.height() <= y.width() * y.height() ? x : y;
        BoundingBox large = small == x ? y : x;
        double centre = small.top() + small.height() / 2;
        return shared / smaller >= SAME_VALUE_INSIDE && large.height() <= SAME_ROW_HEIGHTS * small.height()
                && centre >= large.top() && centre <= large.top() + large.height();
    }

    private static boolean sameFamily(EntityType a, EntityType b) {
        return family(a) == family(b);
    }

    private static EntityType family(EntityType type) {
        return switch (type) {
            case ITIN -> EntityType.SSN;
            case PASSPORT_NUMBER, NATIONAL_ID_NUMBER -> EntityType.DRIVERS_LICENSE_NUMBER;
            default -> type;
        };
    }

    private static double shared(BoundingBox a, BoundingBox b) {
        double w = Math.min(a.left() + a.width(), b.left() + b.width()) - Math.max(a.left(), b.left());
        double h = Math.min(a.top() + a.height(), b.top() + b.height()) - Math.max(a.top(), b.top());
        return w <= 0 || h <= 0 ? 0 : w * h;
    }

    /**
     * One finding that covers both places; the first one's kind, text place and detector are kept. Task 0131 (D8): when
     * one box is far larger than the other (a row-wide box around a value's own), the tighter box is kept.
     */
    private static Candidate union(Candidate a, Candidate b, PageText page) {
        if (a.type() != b.type() && (MicrLine.placed(a) || MicrLine.placed(b))) {
            // Task 0178 (item 2): the MICR value keeps its kind, its place and its box; the other reading joins it.
            Candidate micr = MicrLine.placed(a) ? a : b;
            Candidate other = micr == a ? b : a;
            log.info("PROPOSAL_MERGED path=VISION kind={} page={} into=MICR", other.type(),
                    micr.location().pageNumber());
            return new Candidate(micr.type(), micr.location(), micr.confidence(), micr.source(),
                    micr.origin().with(other.origin()), micr.placement(), micr.valueFingerprint(), micr.kindKey(),
                    micr.evidence());
        }
        BoundingBox x = a.location().boundingBox();
        BoundingBox y = b.location().boundingBox();
        double areaX = x.width() * x.height();
        double areaY = y.width() * y.height();
        BoundingBox both = Math.max(areaX, areaY) > MAX_AREA_RATIO * Math.min(areaX, areaY)
                ? (areaX <= areaY ? x : y)
                : box(Math.min(x.left(), y.left()), Math.min(x.top(), y.top()),
                Math.max(x.left() + x.width(), y.left() + y.width()),
                Math.max(x.top() + x.height(), y.top() + y.height()));
        both = inReaderWordsBand(both, a, b, page);
        both = cardOnItsWords(both, a, b, page);
        double confidence = Math.max(a.confidence(), b.confidence());
        boolean agreement = a.type() == b.type()
                && !a.origin().paths().containsAll(b.origin().paths());
        if (agreement) confidence = Math.min(1.0, confidence + AGREEMENT_BOOST);
        return new Candidate(a.type(), FindingLocation.withBounds(a.location().pageNumber(),
                a.location().startOffset(), a.location().endOffset(), both), confidence, a.source(),
                a.origin().with(b.origin()), placement(a, b), PageBatchFindings.fingerprint(a, b), a.kindKey(),
                a.evidence() != null ? a.evidence() : b.evidence());
    }

    /**
     * Task 0235 (1) (owner 5 Dec 23:16; v6e-12, a licence number's cover cut the date in the row above): where exactly one
     * of the two places is the reader's own words for the value, the merged box keeps its width but its top and bottom
     * stay within those words' box grown by {@link #MARGIN}: a model's box a row tall (a form's cell, a tilted scan) no
     * longer reaches the next row's value. The box is never smaller than the reader's words plus the margin; without the
     * reader's words (both or neither placed that way) it is as before.
     */
    static BoundingBox inReaderWordsBand(BoundingBox both, Candidate a, Candidate b) {
        return inReaderWordsBand(both, a, b, null);
    }

    /**
     * Task 0238 (v6e-12 again, B's round on 0235: the margin above the licence number's words still lay over the bottom
     * of the date in the row above, 15% of its height): with the page's words, the margin above and below the reader's
     * words stops halfway to a word of another row that lies across the box. The reader's words themselves are always
     * covered; a word whose centre lies within their height is the value's own row and stops nothing.
     */
    static BoundingBox inReaderWordsBand(BoundingBox both, Candidate a, Candidate b, PageText page) {
        boolean byA = readerWords(a);
        boolean byB = readerWords(b);
        if (byA == byB || both == null) return both;
        BoundingBox words = (byA ? a : b).location().boundingBox();
        if (words == null) return both;
        double wordsTop = words.top();
        double wordsBottom = words.top() + words.height();
        double top = Math.max(both.top(), wordsTop - MARGIN);
        double bottom = Math.min(both.top() + both.height(), wordsBottom + MARGIN);
        if (page != null) {
            double left = both.left();
            double right = both.left() + both.width();
            for (OcrLabelBinding.Word w : OcrLabelBinding.words(page)) {
                if (w.right() <= left || w.left() >= right) continue;
                double centre = w.centre();
                if (centre >= wordsTop && centre <= wordsBottom) continue;
                double wBottom = w.top() + w.height();
                if (centre < wordsTop && wBottom <= wordsTop) top = Math.max(top, (wBottom + wordsTop) / 2);
                else if (centre > wordsBottom && w.top() >= wordsBottom) {
                    bottom = Math.min(bottom, (w.top() + wordsBottom) / 2);
                }
            }
        }
        if (top == both.top() && bottom == both.top() + both.height()) return both;
        return box(both.left(), top, both.left() + both.width(), bottom);
    }

    /** {@code securedoc.detection.held-cover-whole-value.enabled}, default off: see {@link #fromItem}. */
    private static volatile boolean heldCoverWholeValue =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.HELD_COVER_WHOLE_VALUE_DEFAULT);

    /** Switches it (the detection service's wiring at start; tests set and reset it). */
    static void heldCoverWholeValue(boolean on) {
        heldCoverWholeValue = on;
    }

    /** {@code securedoc.detection.held-box-onto-row-value.enabled}, default off: see {@link #fromItem}. */
    private static volatile boolean heldBoxOntoRowValue =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.HELD_BOX_ONTO_ROW_VALUE_DEFAULT);

    /** Switches it (the detection service's wiring at start; tests set and reset it). */
    static void heldBoxOntoRowValue(boolean on) {
        heldBoxOntoRowValue = on;
    }

    /** {@code securedoc.detection.look-alike-digits-to-person.enabled}, default off: see {@link #lookAlikeDigits}. */
    private static volatile boolean lookAlikeDigitsToPerson =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.LOOK_ALIKE_DIGITS_TO_PERSON_DEFAULT);

    /** Switches it (the detection service's wiring at start; tests set and reset it). */
    static void lookAlikeDigitsToPerson(boolean on) {
        lookAlikeDigitsToPerson = on;
    }

    /**
     * A value the model read under its kind's own label, valid in its shape, whose box words fail the shape only because
     * OCR read some of its digits as other marks ("$87-65-4320" for "987-65-4320"): the same value, read worse by one
     * reader. It is never dropped; a person decides, on the model's box. The page's value must match the model's
     * character for character, every separator in its place, each difference a digit of the model's read as a
     * non-digit. A box on another value (a digit read as another digit) or on no digits at all stays as before.
     */
    static boolean lookAlikeDigits(EntityType type, PageText page, BoundingBox box, VisionPageResult.Item item,
                                   LocalDate today, OwnLabelRule.LastFour lastFour) {
        if (!lookAlikeDigitsToPerson || item == null || item.text() == null || item.labelWords() == null || page == null) {
            return false;
        }
        if (!lookAlikeReading(item.text(), OcrLabelBinding.valueIn(page, box))) return false;
        if (ownWords(type, item, today, lastFour).covers()) return true;
        // Its value read as another kind (a 9xx number under an SSN label is an ITIN): valid as that kind is enough,
        // as either digit may be the misread one and the person decides the kind too.
        EntityType ofValue = OwnLabelRule.kindOfValue(type, item.text());
        return ofValue != null && ofValue != type && ownWords(ofValue, item, today, lastFour).covers();
    }

    /** With the switch on, the page's value in {@code box} is the model's read worse ({@link #lookAlikeReading}). */
    private static boolean lookAlikeRead(VisionPageResult.Item item, BoundingBox box, PageText page) {
        return lookAlikeDigitsToPerson && page != null && item.text() != null
                && lookAlikeReading(item.text(), OcrLabelBinding.valueIn(page, box));
    }

    /**
     * {@code read} is {@code own} read worse: the same length (spaces aside), the same character at every place but at
     * least one where a digit of {@code own} was read as a non-digit, and a digit somewhere in {@code read}.
     */
    static boolean lookAlikeReading(String own, String read) {
        if (own == null || read == null) return false;
        String o = own.replaceAll("\\s+", "");
        String r = read.replaceAll("\\s+", "");
        if (o.isEmpty() || o.length() != r.length() || !r.matches("(?s).*\\d.*")) return false;
        int differ = 0;
        for (int i = 0; i < o.length(); i++) {
            if (o.charAt(i) == r.charAt(i)) continue;
            if (!Character.isDigit(o.charAt(i)) || Character.isDigit(r.charAt(i))) return false;
            differ++;
        }
        return differ > 0;
    }

    /** W10 (ts1w-13's AZ card deposit date): {@code securedoc.detection.vision-card-box-trim.enabled}, default off. */
    private static volatile boolean cardBoxTrim;

    /** W10: switches it (the detection service's wiring at start; tests set and reset it). */
    static void cardBoxTrim(boolean on) {
        cardBoxTrim = on;
    }

    /** W10: the most digits the part of a vision box cut away may hold (fewer than any card's). */
    static final int TRIM_MAX_CUT_DIGITS = 11;

    /**
     * W10 (ts1w-13, round 20261214-173538, "Deposit paid by card <card> on <date>."): the reader placed a card on its own
     * words and the vision model's box for the same card ran on over "on <date>"; the union covered the date. With the
     * switch on, a card the reader placed on its words (13 to 19 digits at its text place) keeps its merged box only as
     * wide as those words and {@link #MARGIN}. Fail closed: the box stays whole when a word with a digit lies across the
     * new edge, or the words cut away hold more than {@link #TRIM_MAX_CUT_DIGITS} digits together; a card-like word
     * ({@link #cardLikeWord}, a misread card group) counts its look-alikes as digits, and one lying across the edge or
     * right beside the card's words on their row keeps the whole box. Top and bottom are
     * {@link #inReaderWordsBand}'s. Replay (all 14 Dec traces): 7 boxes over a must-not value, none over a true one.
     */
    static BoundingBox cardOnItsWords(BoundingBox both, Candidate a, Candidate b, PageText page) {
        if (!cardBoxTrim || both == null || page == null || a.type() != EntityType.CREDIT_CARD_NUMBER
                || b.type() != EntityType.CREDIT_CARD_NUMBER) {
            return both;
        }
        boolean byA = readerWords(a);
        if (byA == readerWords(b)) return both;
        Candidate reader = byA ? a : b;
        BoundingBox words = reader.location().boundingBox();
        int start = reader.location().startOffset();
        int end = reader.location().endOffset();
        if (words == null || start < 0 || end <= start || end > page.text().length()) return both;
        int digits = page.text().substring(start, end).replaceAll("\\D", "").length();
        if (digits < 13 || digits > 19) return both;
        double bothRight = both.left() + both.width();
        double left = Math.max(both.left(), words.left() - MARGIN);
        double right = Math.min(bothRight, words.left() + words.width() + MARGIN);
        if (left == both.left() && right == bothRight) return both;
        if (right <= left) return both;
        int cutDigits = 0;
        for (OcrLabelBinding.Word w : OcrLabelBinding.words(page)) {
            if (w.top() + w.height() <= both.top() || w.top() >= both.top() + both.height()) continue;
            if (w.right() <= both.left() || w.left() >= bothRight) continue;
            if (w.left() >= left && w.right() <= right) continue;
            boolean cardLike = cardLikeWord(w.raw());
            int d = cardLike ? w.raw().replaceAll("[^0-9OoIl|SB]", "").length() : w.raw().replaceAll("\\D", "").length();
            if (d == 0) continue;
            boolean across = w.left() < right && w.right() > left;
            if (across) return both;
            if (cardLike && besideOnItsRow(w, words)) return both;
            cutDigits += d;
        }
        if (cutDigits > TRIM_MAX_CUT_DIGITS) return both;
        return box(left, both.top(), right, both.top() + both.height());
    }

    /**
     * C's look of 9576846a: a word made only of digits and OCR's digit look-alikes (the rules' own {@code [0-9OoIl|SB]},
     * dashes allowed, end punctuation ignored), two or more of them: a card group OCR misread ("lll1", "S0l2"). Dates
     * ("02/11/2026") and words ("on", "Exp") are not.
     */
    static boolean cardLikeWord(String raw) {
        String w = raw.replaceAll("[.,;:]+$", "");
        return w.replace("-", "").length() >= 2 && w.matches("[0-9OoIl|SB-]+");
    }

    /** Next to the reader's card words on their own row: a gap of at most two word heights, the centre in their band. */
    private static boolean besideOnItsRow(OcrLabelBinding.Word w, BoundingBox words) {
        double c = w.centre();
        if (c < words.top() || c > words.top() + words.height()) return false;
        double gap = w.left() >= words.left() + words.width() ? w.left() - (words.left() + words.width())
                : words.left() - w.right();
        return gap <= 2 * words.height();
    }

    private static boolean readerWords(Candidate c) {
        return c.placement() != null && c.placement().how() == FindingPlacement.How.READER_WORDS
                && !c.origin().paths().contains(DetectionPath.VISION);
    }

    /**
     * The merged finding's placement. Task 0163 (E11): two kinds that are not one family at one place go to a person,
     * {@code KINDS_DISAGREE} (the text kind no longer wins silently). Otherwise the first one's, unless it asks for a
     * person and the other reader placed the value itself.
     */
    private static FindingPlacement placement(Candidate a, Candidate b) {
        FindingPlacement first = a.placement() != null ? a.placement() : b.placement();
        if (!sameFamily(a.type(), b.type())) {
            FindingPlacement base = first != null ? first : FindingPlacement.automatic(Reader.VISION, Method.AI_MODEL,
                    How.MODEL_BOX);
            return FindingPlacement.forPerson(base.reader(), base.method(), base.how(), FindingPlacement.KINDS_DISAGREE);
        }
        if (a.placement() != null && a.placement().reason() != null && !KIND_REASONS.contains(a.placement().reason())
                && b.placement() != null && b.placement().reason() == null) {
            return b.placement();
        }
        return first;
    }

    /** Reasons about the kind, not the place: another reader's box does not settle them. */
    private static final Set<String> KIND_REASONS = Set.of(FindingPlacement.KIND_UNSURE, FindingPlacement.KINDS_DISAGREE);

    // -------------------------------------------------------------------------------- the file of one vision job

    static void write(DataOutputStream out, VisionPageResult result) throws IOException {
        out.writeInt(result.page());
        out.writeBoolean(result.read());
        PageBatchFiles.writeText(out, result.code() == null ? "" : result.code());
        PageBatchFiles.writeText(out, result.reason() == null ? "" : result.reason());
        PageBatchFiles.writeText(out, result.model() == null ? "" : result.model().encode());
        out.writeBoolean(result.incomplete());
        out.writeInt(result.items().size());
        for (VisionPageResult.Item item : result.items()) {
            PageBatchFiles.writeText(out, item.kind().name() + (item.checkLine() ? CHECK_LINE : ""));
            out.writeDouble(item.box().left());
            out.writeDouble(item.box().top());
            out.writeDouble(item.box().width());
            out.writeDouble(item.box().height());
        }
        // Task 0184: each item's characters and label words, after the items, so a file written before has none.
        out.writeInt(WORDS);
        for (VisionPageResult.Item item : result.items()) {
            PageBatchFiles.writeText(out, item.text() == null ? "" : item.text());
            PageBatchFiles.writeText(out, item.labelWords() == null ? "" : item.labelWords());
        }
    }

    /** Task 0184: marks the items' words section of a vision job's file. */
    private static final int WORDS = 0x4C565731;

    static VisionPageResult read(DataInputStream in) throws IOException {
        int page = in.readInt();
        boolean read = in.readBoolean();
        String code = emptyToNull(PageBatchFiles.readText(in));
        String reason = emptyToNull(PageBatchFiles.readText(in));
        String model = emptyToNull(PageBatchFiles.readText(in));
        boolean incomplete = in.readBoolean();
        int count = in.readInt();
        List<VisionPageResult.Item> items = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String kind = PageBatchFiles.readText(in);
            boolean checkLine = kind.endsWith(CHECK_LINE);
            items.add(new VisionPageResult.Item(VisionPageResult.Kind.valueOf(checkLine
                    ? kind.substring(0, kind.length() - CHECK_LINE.length()) : kind), BoundingBox.of(in.readDouble(),
                    in.readDouble(), in.readDouble(), in.readDouble()), checkLine));
        }
        if (in.available() > 0) {
            if (in.readInt() != WORDS) throw new IOException("Unknown section in a vision job's file");
            for (int i = 0; i < items.size(); i++) {
                VisionPageResult.Item item = items.get(i);
                items.set(i, new VisionPageResult.Item(item.kind(), item.box(), item.checkLine(),
                        PageBatchFiles.readText(in), PageBatchFiles.readText(in)));
            }
        }
        return new VisionPageResult(page, read, code, reason, model == null ? null : AiModel.decode(model), items,
                incomplete);
    }

    private static String emptyToNull(String text) {
        return text.isEmpty() ? null : text;
    }
}
