package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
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
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * W10 (ssn-named-kind-quote; C's look 14 Dec 16:15, design chat 16:41): a value detection let go as a business number
 * is let go by the final check only as itself: the same page, its own place and its 9 digits. A true SSN on the same row
 * and a copy of the same digits on another line are held. Switch off, releases unknown or unreadable: held as before.
 * Made-up values; kinds and reasons asserted, never a value.
 */
class FinalCheckNamedKindReleaseTest {
    // Made up for these tests (an ascending-digit pattern, not a real number).
    private static final String MADE_UP_SSN = "234-56-7891";

    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();

    private static final String ROW = "Service Reference: 412-55-7310";
    /** The released value's box: the word at column 19 of line 0, as {@link #reading} places it. */
    private static final BoundingBox AT_ROW = box(0, 19, 11);

    private static BoundingBox box(int line, int column, int length) {
        return BoundingBox.of(0.05 + column * 0.01, 0.05 + line * 0.04, length * 0.01, 0.03);
    }

    private static Supplier<List<FinalPatternCheck.Released>> released(BoundingBox box, String digits) {
        return () -> List.of(new FinalPatternCheck.Released(1, EntityType.SSN, box, digits));
    }

    @Test
    @DisplayName("C 1: the released value at its own place, with its digits, is not held again; switch off, it is")
    void theReleasedValueIsNotHeldAgain() {
        assertEquals("[SSN/OTHER_LABEL_CLAIMS]", kinds(check(ROW, false, null)), "today, without a release");
        assertEquals("[]", kinds(check(ROW, true, released(AT_ROW, "412557310"))));
        assertEquals("[SSN/OTHER_LABEL_CLAIMS]", kinds(check(ROW, false, released(AT_ROW, "412557310"))),
                "switch off: the release is not read");
    }

    @Test
    @DisplayName("C 2: a true SSN on the same row is still held")
    void aTrueSsnOnTheSameRowIsHeld() {
        List<Finding> held = check(ROW + " SSN: " + MADE_UP_SSN, true, released(AT_ROW, "412557310"));
        assertEquals(1, held.size(), kinds(held));
        assertEquals(EntityType.SSN, held.get(0).entityType());
    }

    @Test
    @DisplayName("C 3: a copy of the released digits on another line, with no quote, is held")
    void aCopyElsewhereIsHeld() {
        List<Finding> held = check(ROW + "\n412-55-7310", true, released(AT_ROW, "412557310"));
        assertEquals(1, held.size(), kinds(held));
        assertEquals(EntityType.SSN, held.get(0).entityType());
    }

    @Test
    @DisplayName("other digits at the place, or another place, and the value is held")
    void otherDigitsOrPlaceHold() {
        assertEquals("[SSN/OTHER_LABEL_CLAIMS]", kinds(check(ROW, true, released(AT_ROW, "412557311"))));
        assertEquals("[SSN/OTHER_LABEL_CLAIMS]", kinds(check(ROW, true, released(box(3, 19, 11), "412557310"))));
        assertEquals("[SSN/OTHER_LABEL_CLAIMS]", kinds(check(ROW, true, released(AT_ROW, ""))));
    }

    @Test
    @DisplayName("fail closed: releases not given or unreadable, and the value is held")
    void unknownReleasesHold() {
        assertEquals("[SSN/OTHER_LABEL_CLAIMS]", kinds(check(ROW, true, null)));
        assertEquals("[SSN/OTHER_LABEL_CLAIMS]", kinds(check(ROW, true, () -> {
            throw new IllegalStateException("not read");
        })));
    }

    private List<Finding> check(String text, boolean on, Supplier<List<FinalPatternCheck.Released>> releases) {
        return new FinalPatternCheck(reading(text, true), new LocalRuleBasedDetectionAdapter())
                .withNamedKindRelease(on)
                .run(tenant, document, policy(), InputStream::nullInputStream, List.of(), List.of(), List.of(), Set.of(),
                        List.of(), FinalPatternCheck.Moment.BEFORE_KEEPING, null, Set::of, null, releases)
                .pagesToCheck();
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
