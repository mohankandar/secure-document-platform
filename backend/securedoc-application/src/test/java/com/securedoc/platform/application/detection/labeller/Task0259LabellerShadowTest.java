package com.securedoc.platform.application.detection.labeller;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.WordLabellerPort;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Confidence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0259: the labeller in shadow mode counts, logs counts only, and never changes or stops detection. */
class Task0259LabellerShadowTest {

    private static final DocumentId DOCUMENT = DocumentId.generate();
    private static final TenantId TENANT = TenantId.generate();
    // Made-up values only.
    private static final String[] WORDS = {"SSN", "900-12-3456", "Loan", "No.", "4417-22", "Account", "12345678901"};

    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void capture() {
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(LabellerShadow.class)).addAppender(logs);
    }

    @AfterEach
    void release() {
        ((Logger) LoggerFactory.getLogger(LabellerShadow.class)).detachAppender(logs);
    }

    @Test
    @DisplayName("agree, kind differs, labeller only, rules only and a look-alike under a finding are counted")
    void counts() {
        PageText page = page(WORDS);
        // Tags per word: SSN label, SSN value, O, O, look-alike id, account label, account value.
        WordLabellerPort labeller = tags("B-SSN-LABEL", "B-SSN-VALUE", "O", "O", "B-OTHER_ID-VALUE",
                "B-ACCOUNT-LABEL", "B-ACCOUNT-VALUE");
        List<Finding> findings = List.of(
                finding(EntityType.SSN, page, 1),                    // agrees with the labeller's SSN
                finding(EntityType.BANK_ROUTING_NUMBER, page, 6),    // the labeller says account: kind differs
                finding(EntityType.PIN, page, 4),                    // the labeller says look-alike
                finding(EntityType.PERSON_NAME, page, 2));           // a kind the labeller does not know: ignored
        Optional<LabellerShadow.Counts> counts = new LabellerShadow(labeller)
                .compare(DOCUMENT, Map.of(1, page), findings);
        // rulesOnly 1: the PIN finding has no labeller value of a sensitive kind over it. Per kind: the SSN agrees, the
        // PIN is the rules' only; a kind that differs is not counted per kind.
        assertEquals(new LabellerShadow.Counts(1, 0, 1, 1, 0, 1, 1, new TreeMap<>(Map.of(
                "SSN", new LabellerShadow.KindCounts(1, 0, 0),
                "PIN", new LabellerShadow.KindCounts(0, 0, 1)))), counts.orElseThrow());
        String line = only("LABELLER_SHADOW");
        assertTrue(line.contains("agree=1 kindDiffers=1 labellerOnly=0 rulesOnly=1 lookAlikeOverFinding=1"
                + " byKind=PIN:0/0/1,SSN:1/0/0 "), line);
        assertTrue(line.contains("labeller=v1"), line);
    }

    @Test
    @DisplayName("a value only the labeller finds is labellerOnly; the log holds counts, never a word of the page")
    void labellerOnlyAndNoPageText() {
        PageText page = page(WORDS);
        WordLabellerPort labeller = tags("O", "B-SSN-VALUE", "O", "O", "O", "O", "B-ACCOUNT-VALUE");
        LabellerShadow.Counts counts = new LabellerShadow(labeller).compare(DOCUMENT, Map.of(1, page), List.of())
                .orElseThrow();
        assertEquals(2, counts.labellerOnly());
        for (ILoggingEvent e : logs.list) {
            // The labeller's kind names (byKind=SSN:...) are logged by design; every other word of the page is not.
            for (String w : WORDS) {
                if (LabellerShadow.KINDS.containsKey(w)) continue;
                assertFalse(e.getFormattedMessage().contains(w), "page text in the log");
            }
        }
    }

    @Test
    @DisplayName("per kind (7 Dec 03:20): counts add up over pages under the labeller's kind names; none gives byKind=-")
    void perKindOverPages() {
        PageText one = page(WORDS);
        PageText two = new PageText(2, one.width(), one.height(), one.text(), one.spans());
        WordLabellerPort labeller = tags("O", "B-SSN-VALUE", "O", "O", "O", "O", "B-ACCOUNT-VALUE");
        List<Finding> findings = List.of(finding(EntityType.SSN, one, 1),
                finding(EntityType.DATE_OF_BIRTH, two, 2));
        LabellerShadow.Counts counts = new LabellerShadow(labeller)
                .compare(DOCUMENT, Map.of(1, one, 2, two), findings).orElseThrow();
        // Page 1: SSN agrees, account labeller only. Page 2: SSN and account labeller only, the date the rules' only.
        assertEquals(Map.of("ACCOUNT", new LabellerShadow.KindCounts(0, 2, 0),
                "DOB", new LabellerShadow.KindCounts(0, 0, 1),
                "SSN", new LabellerShadow.KindCounts(1, 1, 0)), counts.byKind());
        assertEquals(counts.agree(), counts.byKind().values().stream().mapToInt(LabellerShadow.KindCounts::agree).sum());
        assertEquals(counts.labellerOnly(),
                counts.byKind().values().stream().mapToInt(LabellerShadow.KindCounts::labellerOnly).sum());
        assertEquals(counts.rulesOnly(),
                counts.byKind().values().stream().mapToInt(LabellerShadow.KindCounts::rulesOnly).sum());
        assertTrue(only("LABELLER_SHADOW").contains(" byKind=ACCOUNT:0/2/0,DOB:0/0/1,SSN:1/1/0 "));

        logs.list.clear();
        new LabellerShadow(tags("O", "O", "O", "O", "O", "O", "O")).compare(DOCUMENT, Map.of(1, one), List.of());
        assertTrue(only("LABELLER_SHADOW").contains(" byKind=- "));
    }

    @Test
    @DisplayName("a value read as two words, B- then I- of one kind, is one value; an I- of another kind starts one")
    void spans() {
        PageText page = page("Card", "4111", "1111", "1111", "1111");
        var words = com.securedoc.platform.application.detection.ownlabel.PageWords.fromPageText(page).words();
        List<LabellerShadow.Span> spans = LabellerShadow.spans(words, labels("B-CARD-LABEL", "B-CARD-VALUE",
                "I-CARD-VALUE", "I-PIN-VALUE", "I-PIN-VALUE"));
        assertEquals(List.of(new LabellerShadow.Span("CARD", words.get(1).start(), words.get(2).end()),
                new LabellerShadow.Span("PIN", words.get(3).start(), words.get(4).end())), spans);
    }

    @Test
    @DisplayName("a page without word boxes is skipped and the labeller is not asked")
    void noBoxesSkipped() {
        List<List<WordLabellerPort.Word>> asked = new ArrayList<>();
        WordLabellerPort labeller = words -> {
            asked.add(words);
            return new WordLabellerPort.Labels("v1", List.of());
        };
        PageText plain = new PageText(1, 1000, 1400, "SSN 900-12-3456", List.of());
        LabellerShadow.Counts counts = new LabellerShadow(labeller).compare(DOCUMENT, Map.of(1, plain), List.of())
                .orElseThrow();
        assertEquals(new LabellerShadow.Counts(1, 1, 0, 0, 0, 0, 0), counts);
        assertTrue(asked.isEmpty());
    }

    @Test
    @DisplayName("the labeller unavailable: LABELLER_FALLBACK with its reason code, nothing thrown")
    void unavailableFallsBack() {
        WordLabellerPort labeller = words -> {
            throw new WordLabellerPort.Unavailable("CONNECT_FAILED");
        };
        assertTrue(new LabellerShadow(labeller).compare(DOCUMENT, Map.of(1, page(WORDS)), List.of()).isEmpty());
        assertEquals("LABELLER_FALLBACK document=" + DOCUMENT + " reason=CONNECT_FAILED", only("LABELLER_FALLBACK"));
    }

    @Test
    @DisplayName("a wrong answer (labels not one per word) or a runtime failure falls back, nothing thrown")
    void wrongAnswerFallsBack() {
        WordLabellerPort shortAnswer = words -> new WordLabellerPort.Labels("v1", labels("O"));
        assertTrue(new LabellerShadow(shortAnswer).compare(DOCUMENT, Map.of(1, page(WORDS)), List.of()).isEmpty());
        WordLabellerPort broken = words -> {
            throw new IllegalStateException("boom 900-12-3456");
        };
        assertTrue(new LabellerShadow(broken).compare(DOCUMENT, Map.of(1, page(WORDS)), List.of()).isEmpty());
        List<String> lines = logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertEquals(List.of("LABELLER_FALLBACK document=" + DOCUMENT + " reason=BAD_ANSWER",
                "LABELLER_FALLBACK document=" + DOCUMENT + " reason=IllegalStateException"), lines);
    }

    @Test
    @DisplayName("the words sent are the page's, with their boxes as fractions and the confidence held to 0-1")
    void wordsSent() {
        List<List<WordLabellerPort.Word>> asked = new ArrayList<>();
        WordLabellerPort labeller = words -> {
            asked.add(words);
            return new WordLabellerPort.Labels("v1", words.stream().map(w -> new WordLabellerPort.Label("O", 1.0)).toList());
        };
        new LabellerShadow(labeller).compare(DOCUMENT, Map.of(1, page("SSN", "900-12-3456")), List.of());
        assertEquals(1, asked.size());
        assertEquals(List.of("SSN", "900-12-3456"), asked.get(0).stream().map(WordLabellerPort.Word::text).toList());
        assertTrue(asked.get(0).stream().allMatch(w -> w.left() >= 0 && w.left() <= 1 && w.confidence() <= 1));
    }

    @Test
    @DisplayName("the switch: OFF by default and for blank, SHADOW in any case, anything else refuses (fail closed)")
    void engine() {
        assertEquals(LabellerEngine.OFF, LabellerEngine.parse(null));
        assertEquals(LabellerEngine.OFF, LabellerEngine.parse(" "));
        assertEquals(LabellerEngine.OFF, LabellerEngine.parse("off"));
        assertEquals(LabellerEngine.SHADOW, LabellerEngine.parse(" shadow "));
        assertThrows(IllegalStateException.class, () -> LabellerEngine.parse("ON"));
        assertThrows(IllegalStateException.class, () -> LabellerEngine.parse("LIVE"));
    }

    // ---- helpers ----

    /** Words on one line, one span each, boxes as fractions. */
    private static PageText page(String... words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (int i = 0; i < words.length; i++) {
            if (i > 0) text.append(' ');
            int start = text.length();
            text.append(words[i]);
            spans.add(new TextSpan(start, text.length(), 0.05 + 0.12 * i, 0.10, 0.10, 0.015, 0.95));
        }
        return new PageText(1, 1000, 1400, text.toString(), spans);
    }

    /** A finding over the page's word number {@code word}. */
    private static Finding finding(EntityType kind, PageText page, int word) {
        TextSpan s = page.spans().get(word);
        return Finding.create(TENANT, DOCUMENT, kind, FindingLocation.textOnly(page.pageNumber(), s.startOffset(), s.endOffset()),
                Confidence.of(0.9), DetectorSource.of("test", "1"));
    }

    private static List<WordLabellerPort.Label> labels(String... tags) {
        return java.util.Arrays.stream(tags).map(t -> new WordLabellerPort.Label(t, 0.99)).toList();
    }

    private static WordLabellerPort tags(String... tags) {
        Function<List<WordLabellerPort.Word>, WordLabellerPort.Labels> answer =
                words -> new WordLabellerPort.Labels("v1", labels(tags));
        return answer::apply;
    }

    private String only(String event) {
        List<String> lines = logs.list.stream().map(ILoggingEvent::getFormattedMessage)
                .filter(m -> m.startsWith(event)).toList();
        assertEquals(1, lines.size(), lines.toString());
        return lines.get(0);
    }
}
