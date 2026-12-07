package com.securedoc.platform.application.detection.labeller;

import com.securedoc.platform.application.detection.ownlabel.PageWord;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.WordLabellerPort;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Task 0259 (TRAINED-LABELLER.md section 7, shadow mode; design chat 6 Dec 15:07): the trained labeller runs beside the
 * rules. Each page's words are labelled, the labeller's values are compared with the rules' findings on that page, and
 * only counts are logged ({@code LABELLER_SHADOW}). Nothing here changes a finding, and nothing here throws: a failure is
 * logged as {@code LABELLER_FALLBACK} with a reason code, and detection goes on as without it.
 *
 * <p>A labeller value is a run of words tagged {@code B-<KIND>-VALUE} then {@code I-<KIND>-VALUE}; its place is from its
 * first word's start to its last word's end in the page text. It is compared with the findings of the kinds the
 * labeller knows ({@link #KINDS}) whose places overlap it:
 * <ul>
 *   <li>{@code agree}: a finding of the same kind overlaps it;</li>
 *   <li>{@code kindDiffers}: findings overlap it, none of the same kind;</li>
 *   <li>{@code labellerOnly}: no finding overlaps it;</li>
 *   <li>{@code rulesOnly}: a finding of a kind the labeller knows that no labeller value overlaps;</li>
 *   <li>{@code lookAlikeOverFinding}: a value the labeller calls a look-alike (never to be covered) that a finding
 *   overlaps.</li>
 * </ul>
 * A page without word boxes, or one the labeller cannot take (too many words, a word too long), is counted as skipped.
 *
 * <p>Per kind (design chat 7 Dec 03:20): {@code byKind=SSN:agree/labellerOnly/rulesOnly,...}, the labeller's kind
 * names only, in name order, kinds with a count only; {@code byKind=-} when none. A rules-only finding is counted under
 * the labeller's name for its kind.
 */
public final class LabellerShadow {

    private static final Logger log = LoggerFactory.getLogger(LabellerShadow.class);

    /** The labeller's sensitive kinds and the rules' kinds they are. */
    static final Map<String, EntityType> KINDS = Map.ofEntries(
            Map.entry("SSN", EntityType.SSN),
            Map.entry("ITIN", EntityType.ITIN),
            Map.entry("EIN", EntityType.EIN),
            Map.entry("DOB", EntityType.DATE_OF_BIRTH),
            Map.entry("CARD", EntityType.CREDIT_CARD_NUMBER),
            Map.entry("CVV", EntityType.CVV),
            Map.entry("PIN", EntityType.PIN),
            Map.entry("ROUTING", EntityType.BANK_ROUTING_NUMBER),
            Map.entry("ACCOUNT", EntityType.BANK_ACCOUNT_NUMBER),
            Map.entry("DL", EntityType.DRIVERS_LICENSE_NUMBER),
            Map.entry("PASSPORT", EntityType.PASSPORT_NUMBER),
            Map.entry("SCORE", EntityType.CREDIT_SCORE));

    /** Look-alike values: shaped like a sensitive value, never to be covered. */
    static final List<String> LOOK_ALIKES = List.of("OTHER_ID", "OTHER_DATE");

    /** What the reading service's labeller takes (reading-service/labeller_model.py MAX_WORDS, MAX_TEXT). */
    static final int MAX_WORDS = 5000;
    static final int MAX_TEXT = 200;

    private final WordLabellerPort labeller;

    public LabellerShadow(WordLabellerPort labeller) {
        this.labeller = Objects.requireNonNull(labeller);
    }

    /** One labeller kind's counts. */
    public record KindCounts(int agree, int labellerOnly, int rulesOnly) {
        KindCounts plus(KindCounts o) {
            return new KindCounts(agree + o.agree, labellerOnly + o.labellerOnly, rulesOnly + o.rulesOnly);
        }
    }

    /** The counts of one comparison (all pages given), and per labeller kind ({@code byKind}, sorted by name). */
    public record Counts(int pages, int skipped, int agree, int kindDiffers, int labellerOnly, int rulesOnly,
                         int lookAlikeOverFinding, SortedMap<String, KindCounts> byKind) {
        static final Counts NONE = new Counts(0, 0, 0, 0, 0, 0, 0);

        public Counts {
            byKind = Collections.unmodifiableSortedMap(new TreeMap<>(byKind));
        }

        public Counts(int pages, int skipped, int agree, int kindDiffers, int labellerOnly, int rulesOnly,
                      int lookAlikeOverFinding) {
            this(pages, skipped, agree, kindDiffers, labellerOnly, rulesOnly, lookAlikeOverFinding, new TreeMap<>());
        }

        Counts plus(Counts o) {
            SortedMap<String, KindCounts> kinds = new TreeMap<>(byKind);
            o.byKind.forEach((k, v) -> kinds.merge(k, v, KindCounts::plus));
            return new Counts(pages + o.pages, skipped + o.skipped, agree + o.agree, kindDiffers + o.kindDiffers,
                    labellerOnly + o.labellerOnly, rulesOnly + o.rulesOnly, lookAlikeOverFinding + o.lookAlikeOverFinding,
                    kinds);
        }

        /** {@code SSN:1/0/2,DOB:0/1/0} (agree/labellerOnly/rulesOnly), or {@code -} when no kind has a count. */
        String byKindLine() {
            if (byKind.isEmpty()) return "-";
            StringBuilder b = new StringBuilder();
            byKind.forEach((k, v) -> b.append(b.isEmpty() ? "" : ",").append(k).append(':').append(v.agree())
                    .append('/').append(v.labellerOnly()).append('/').append(v.rulesOnly()));
            return b.toString();
        }
    }

    /** A value the labeller found: its kind (as tagged) and its place in the page text. */
    record Span(String kind, int start, int end) {
        boolean overlaps(int s, int e) {
            return start < e && s < end;
        }
    }

    /**
     * Labels the pages and logs the counts. Never throws; answers the counts, or empty when the labeller failed (then
     * {@code LABELLER_FALLBACK} is logged).
     */
    public Optional<Counts> compare(DocumentId document, Map<Integer, PageText> pages, List<Finding> findings) {
        long started = System.nanoTime();
        try {
            Counts total = Counts.NONE;
            String version = "";
            for (Map.Entry<Integer, PageText> page : new TreeMap<>(pages).entrySet()) {
                PageWords words = PageWords.fromPageText(page.getValue());
                if (!labellable(words)) {
                    total = total.plus(new Counts(1, 1, 0, 0, 0, 0, 0));
                    continue;
                }
                List<Finding> onPage = findings.stream().filter(f -> placed(f, page.getKey())).toList();
                if (words.words().isEmpty()) {
                    total = total.plus(count(List.of(), onPage));
                    continue;
                }
                WordLabellerPort.Labels labels = labeller.label(words.words().stream()
                        .map(w -> new WordLabellerPort.Word(w.text(), w.left(), w.top(), w.width(), w.height(),
                                Math.min(Math.max(w.confidence(), 0.0), 1.0)))
                        .toList());
                if (labels.labels().size() != words.words().size()) throw new WordLabellerPort.Unavailable("BAD_ANSWER");
                version = labels.version();
                total = total.plus(count(spans(words.words(), labels.labels()), onPage));
            }
            log.info("LABELLER_SHADOW document={} pages={} skipped={} agree={} kindDiffers={} labellerOnly={} "
                            + "rulesOnly={} lookAlikeOverFinding={} byKind={} labeller={} ms={}", document,
                    total.pages(), total.skipped(), total.agree(), total.kindDiffers(), total.labellerOnly(),
                    total.rulesOnly(), total.lookAlikeOverFinding(), total.byKindLine(), safe(version),
                    (System.nanoTime() - started) / 1_000_000);
            return Optional.of(total);
        } catch (WordLabellerPort.Unavailable e) {
            log.info("LABELLER_FALLBACK document={} reason={}", document, safe(e.reason()));
        } catch (RuntimeException e) {
            log.info("LABELLER_FALLBACK document={} reason={}", document, e.getClass().getSimpleName());
        }
        return Optional.empty();
    }

    /** Words with real boxes on the page, as many and as long as the labeller takes. */
    static boolean labellable(PageWords words) {
        if (!words.boxesKnown() || words.words().size() > MAX_WORDS) return false;
        for (PageWord w : words.words()) {
            if (w.text().length() > MAX_TEXT || !fraction(w.left()) || !fraction(w.top()) || !fraction(w.width())
                    || !fraction(w.height())) {
                return false;
            }
        }
        return true;
    }

    private static boolean fraction(double v) {
        return Double.isFinite(v) && v >= 0 && v <= 1;
    }

    private static boolean placed(Finding f, int page) {
        FindingLocation at = f.location();
        return at != null && at.pageNumber() == page && at.endOffset() > at.startOffset();
    }

    /** The labeller's values: a B- tag starts one, an I- tag of the same kind goes on, an I- tag of another starts one. */
    static List<Span> spans(List<PageWord> words, List<WordLabellerPort.Label> labels) {
        List<Span> out = new ArrayList<>();
        String kind = null;
        int start = 0;
        int end = 0;
        for (int i = 0; i < words.size(); i++) {
            String tag = labels.get(i).tag();
            String k = valueKind(tag);
            boolean goesOn = k != null && k.equals(kind) && tag.startsWith("I-");
            if (!goesOn) {
                if (kind != null) out.add(new Span(kind, start, end));
                kind = k;
                start = words.get(i).start();
            }
            end = words.get(i).end();
        }
        if (kind != null) out.add(new Span(kind, start, end));
        return out;
    }

    /** {@code SSN} for {@code B-SSN-VALUE} or {@code I-SSN-VALUE}; null for O, a label tag or anything else. */
    static String valueKind(String tag) {
        if (tag == null || !(tag.startsWith("B-") || tag.startsWith("I-")) || !tag.endsWith("-VALUE")) return null;
        String kind = tag.substring(2, tag.length() - "-VALUE".length());
        return KINDS.containsKey(kind) || LOOK_ALIKES.contains(kind) ? kind : null;
    }

    static Counts count(List<Span> spans, List<Finding> onPage) {
        List<Finding> known = onPage.stream().filter(f -> KINDS.containsValue(f.entityType())).toList();
        int agree = 0;
        int kindDiffers = 0;
        int labellerOnly = 0;
        int lookAlike = 0;
        SortedMap<String, KindCounts> byKind = new TreeMap<>();
        for (Span s : spans) {
            List<Finding> over = known.stream()
                    .filter(f -> s.overlaps(f.location().startOffset(), f.location().endOffset())).toList();
            EntityType kind = KINDS.get(s.kind());
            if (kind == null) {
                if (!over.isEmpty()) lookAlike++;
            } else if (over.isEmpty()) {
                labellerOnly++;
                byKind.merge(s.kind(), new KindCounts(0, 1, 0), KindCounts::plus);
            } else if (over.stream().anyMatch(f -> f.entityType() == kind)) {
                agree++;
                byKind.merge(s.kind(), new KindCounts(1, 0, 0), KindCounts::plus);
            } else {
                kindDiffers++;
            }
        }
        List<Finding> rulesOnly = known.stream()
                .filter(f -> spans.stream().noneMatch(s -> KINDS.containsKey(s.kind())
                        && s.overlaps(f.location().startOffset(), f.location().endOffset())))
                .toList();
        for (Finding f : rulesOnly) {
            byKind.merge(labellerKind(f.entityType()), new KindCounts(0, 0, 1), KindCounts::plus);
        }
        return new Counts(1, 0, agree, kindDiffers, labellerOnly, rulesOnly.size(), lookAlike, byKind);
    }

    /** The labeller's name for a rules kind it knows ({@link #KINDS} is one to one). */
    static String labellerKind(EntityType type) {
        return KINDS.entrySet().stream().filter(e -> e.getValue() == type).map(Map.Entry::getKey).findFirst()
                .orElseThrow();
    }

    /** A version or reason code as logged: letters, digits, '_', '-', '.', at most 40. */
    private static String safe(String s) {
        if (s == null) return "";
        String t = s.replaceAll("[^A-Za-z0-9_.-]", "");
        return t.length() > 40 ? t.substring(0, 40) : t;
    }
}
