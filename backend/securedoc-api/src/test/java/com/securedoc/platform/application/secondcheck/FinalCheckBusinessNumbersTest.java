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
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * W10 cause 1 (round 20261214-150239; 17 of 21 wrong covers): with other-label-beats-shape on, detection let an
 * SSN-shaped business reference go, and the final check, running the same rule on the finished page, held it again
 * (OTHER_LABEL_CLAIMS); as proposed it was covered as an SSN. On, the final check lets the same values go by the same
 * test; off, as before. Fake values; kinds and reasons asserted, never a value.
 */
class FinalCheckBusinessNumbersTest {
    // Made up for these tests (an ascending-digit pattern, not a real number).
    private static final String MADE_UP_SSN = "234-56-7891";

    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();

    @Test
    @DisplayName("on: a 'Service Reference' and a 'Reservation Confirmation' caption above are let go; off: held")
    void businessReferencesLetGo() {
        String row = "Owner Sample\nService Reference: 412-55-7310\n";
        assertEquals("[]", kinds(check(row, true)));
        assertEquals("[SSN/OTHER_LABEL_CLAIMS]", kinds(check(row, false)));
        String caption = "Reservation Confirmation No.\n412-55-7310\n";
        assertEquals("[]", kinds(check(caption, true)));
        assertEquals("[SSN/OTHER_LABEL_CLAIMS]", kinds(check(caption, false)));
    }

    @Test
    @DisplayName("on: an own SSN label still holds, and so do the same digits held as an SSN elsewhere on the pages")
    void failClosed() {
        assertEquals("[SSN/LEFT_READABLE]", kinds(check("SSN " + MADE_UP_SSN, true)));
        List<Finding> twice = check("Service Reference: 412-55-7310\nSSN: 412557310\n", true);
        assertEquals(2, twice.size(), kinds(twice));
    }

    @Test
    @DisplayName("on: a reference label not in the language pack ('Reference' alone) still holds")
    void unknownReferenceHolds() {
        assertEquals("[SSN/OTHER_LABEL_CLAIMS]", kinds(check("Reference: 412-55-7310", true)));
    }

    @Test
    @DisplayName("C 10:44: a covered SSN's digits beside a business label (its own cover missed) are held, never let go")
    void aTrueSsnsCopyUnderABusinessLabelIsHeld() {
        // Page 1's "SSN: 412-55-7310" was covered (gone from the finished text); page 3 shows the same digits beside
        // "Account Reference". Detection's finding holds those digits, so the final check holds the copy.
        String page3 = "Account Reference: 412-55-7310\n";
        assertEquals("[SSN/OTHER_LABEL_CLAIMS]", kinds(check(page3, true, () -> Set.of("412557310"))));
        assertEquals("[]", kinds(check(page3, true, () -> Set.of("234567891"))));
    }

    @Test
    @DisplayName("fail closed: no digits given, or they cannot be read, and the business number is held")
    void unknownDigitsHold() {
        String row = "Service Reference: 412-55-7310\n";
        assertEquals("[SSN/OTHER_LABEL_CLAIMS]", kinds(check(row, true, null)));
        assertEquals("[SSN/OTHER_LABEL_CLAIMS]", kinds(check(row, true, () -> null)));
        assertEquals("[SSN/OTHER_LABEL_CLAIMS]", kinds(check(row, true, () -> {
            throw new IllegalStateException("not read");
        })));
    }

    private List<Finding> check(String text, boolean on) {
        return check(text, on, Set::of);
    }

    private List<Finding> check(String text, boolean on, java.util.function.Supplier<Set<String>> detectedSsnDigits) {
        return new FinalPatternCheck(reading(text, true), new LocalRuleBasedDetectionAdapter())
                .withOtherLabelBeatsShape(on)
                .run(tenant, document, policy(), InputStream::nullInputStream, List.of(), List.of(), List.of(), Set.of(),
                        List.of(), FinalPatternCheck.Moment.BEFORE_KEEPING, null, detectedSsnDigits).pagesToCheck();
    }

    /** One native-text page; with {@code places}, a span per word, so held values get boxes as in a real PDF. */
    private static TextExtractionPort reading(String text, boolean places) {
        List<TextSpan> spans = new ArrayList<>();
        if (places) {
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
        }
        PageText page = new PageText(1, 612, 792, text, spans, TextExtractionPort.ExtractionSource.NATIVE_PDF_TEXT, 1.0);
        return (content, mime) -> new TextExtractionPort.TextExtractionOutput(List.of(page), text.length(), true);
    }

    private TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH),
                0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
    }

    /** Kinds and reasons only. */
    private static String kinds(List<Finding> held) {
        return held.stream().map(f -> f.entityType() + "/" + (f.placement() == null ? null : f.placement().reason()))
                .toList().toString();
    }
}
