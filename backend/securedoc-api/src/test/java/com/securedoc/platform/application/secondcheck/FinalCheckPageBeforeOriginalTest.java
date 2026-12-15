package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * W10 cause 4 (round 20261214-150239, ts1w-13's credit application p2; design chat 11:27): a label at the foot of
 * page 1 ("Checking Account") had its number after it; that number was covered, so on the finished page 1 the label
 * looked free and owned the first number of page 2 (task 0167), a ZIP code, held as an account. On, the final check
 * reads the page before as the original: a spent label does not cross; an unspent one still does. Made-up values;
 * kinds and reasons asserted, never a value.
 */
class FinalCheckPageBeforeOriginalTest {
    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();

    private static final String FINISHED_1 = "Applicant: Pat Sample\nPayments are drawn from your Checking Account\n";
    private static final String SPENT_1 = "Applicant: Pat Sample\nPayments are drawn from your Checking Account\n551203348817\n";
    private static final String PAGE_2 = "Washington, DC 200064405\nThe applicant agrees to the terms.\n";

    @Test
    @DisplayName("the ts1w-13 case: off, page 2's top number is held as an account; on, page 1's label is spent in the original")
    void aSpentLabelDoesNotCross() {
        assertEquals("[BANK_ACCOUNT_NUMBER/p2/LEFT_READABLE]", kinds(check(FINISHED_1, PAGE_2, false, original(SPENT_1))));
        assertEquals("[]", kinds(check(FINISHED_1, PAGE_2, true, original(SPENT_1))));
    }

    @Test
    @DisplayName("on: a label with no value after it in the original (unspent) still crosses, as before")
    void anUnspentLabelStillCrosses() {
        assertEquals("[BANK_ACCOUNT_NUMBER/p2/LEFT_READABLE]", kinds(check(FINISHED_1, PAGE_2, true, original(FINISHED_1))));
    }

    @Test
    @DisplayName("on: the original not given, not read, unreadable or blank: held as before (fail closed)")
    void noOriginalHoldsAsBefore() {
        String held = "[BANK_ACCOUNT_NUMBER/p2/LEFT_READABLE]";
        assertEquals(held, kinds(check(FINISHED_1, PAGE_2, true, null)));
        assertEquals(held, kinds(check(FINISHED_1, PAGE_2, true, n -> null)));
        assertEquals(held, kinds(check(FINISHED_1, PAGE_2, true, n -> Map.of())));
        assertEquals(held, kinds(check(FINISHED_1, PAGE_2, true, original(""))));
        assertEquals(held, kinds(check(FINISHED_1, PAGE_2, true, n -> {
            throw new IllegalStateException("not read");
        })));
    }

    @Test
    @DisplayName("on: a value on page 2 under its own label is held whatever page 1 is")
    void anOwnLabelOnThePageStillHolds() {
        String own = "Savings Account 448812907315\nThe applicant agrees to the terms.\n";
        assertEquals(kinds(check(FINISHED_1, own, false, original(SPENT_1))),
                kinds(check(FINISHED_1, own, true, original(SPENT_1))));
        assertEquals(1, check(FINISHED_1, own, true, original(SPENT_1)).size());
    }

    private List<Finding> check(String page1, String page2, boolean on,
                                Function<Set<Integer>, Map<Integer, PageText>> originals) {
        return new FinalPatternCheck(reading(page1, page2), new LocalRuleBasedDetectionAdapter())
                .withPageBeforeFromOriginal(on)
                .run(tenant, document, policy(), InputStream::nullInputStream, List.of(), List.of(), List.of(), Set.of(),
                        List.of(), FinalPatternCheck.Moment.BEFORE_KEEPING, null, Set::of, originals).pagesToCheck();
    }

    private static Function<Set<Integer>, Map<Integer, PageText>> original(String page1) {
        return n -> n.contains(1) ? Map.of(1, page(1, page1)) : Map.of();
    }

    /** A native-text page with a span per word, so labels and values have places as in a real PDF. */
    private static PageText page(int number, String text) {
        List<TextSpan> spans = new ArrayList<>();
        String[] lines = text.split("\n", -1);
        int offset = 0;
        for (int line = 0; line < lines.length; line++) {
            Matcher word = Pattern.compile("\\S+").matcher(lines[line]);
            while (word.find()) {
                spans.add(new TextSpan(offset + word.start(), offset + word.end(), 0.05 + word.start() * 0.01,
                        0.05 + line * 0.04, (word.end() - word.start()) * 0.01, 0.03, 1.0));
            }
            offset += lines[line].length() + 1;
        }
        return new PageText(number, 612, 792, text, spans, TextExtractionPort.ExtractionSource.NATIVE_PDF_TEXT, 1.0);
    }

    private static TextExtractionPort reading(String page1, String page2) {
        List<PageText> pages = List.of(page(1, page1), page(2, page2));
        return (content, mime) -> new TextExtractionPort.TextExtractionOutput(pages, page1.length() + page2.length(), true);
    }

    private TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.SSN, EntityType.BANK_ACCOUNT_NUMBER),
                0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
    }

    /** Kinds, pages and reasons only. */
    private static String kinds(List<Finding> held) {
        return held.stream().map(f -> f.entityType() + "/p" + f.location().pageNumber() + "/"
                + (f.placement() == null ? null : f.placement().reason())).toList().toString();
    }
}
