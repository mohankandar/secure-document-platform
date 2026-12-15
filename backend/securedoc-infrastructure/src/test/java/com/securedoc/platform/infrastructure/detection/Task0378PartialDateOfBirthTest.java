package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0378 (spec DOB-ADR-002; PoC {@code queue/docs/0378-poc}): a partial date of birth under its own label ("Date of
 * birth: May 1985", "DOB XX/XX/1985", "05/1985", a year alone) is covered with the switch on; before, it was not read,
 * or went to a person. Years with no date-of-birth label ("Member since 2004") and whole dates are as before. Through the
 * rules' reader, on a page read with word places. Made-up values.
 */
class Task0378PartialDateOfBirthTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    @AfterEach
    void reset() {
        OwnLabelRule.partialDateOfBirth(false);
    }

    @Test
    void eachPartialShapeUnderItsOwnLabelIsCovered() {
        for (String[] c : new String[][] {{"Date of birth: May 1985", "May 1985"},
                {"Date of birth XX/XX/1985", "XX/XX/1985"}, {"Date of birth 05/1985", "05/1985"},
                {"DOB 1985", "1985"}}) {
            String off = found(c[0]);
            OwnLabelRule.partialDateOfBirth(true);
            assertEquals("DATE_OF_BIRTH=" + c[1] + "@0.95", found(c[0]), c[0] + " (off: " + off + ")");
            OwnLabelRule.partialDateOfBirth(false);
            assertEquals(off, found(c[0]));
            assertEquals(false, off.equals("DATE_OF_BIRTH=" + c[1] + "@0.95"), "off differs: " + c[0]);
        }
    }

    @Test
    void yearsWithNoBirthLabelAndWholeDatesAreAsBefore() {
        for (String text : List.of("Member since 2004", "Established in 1998. Date of birth is asked below.",
                "Invoice date 12/2025", "Date of birth 05/12/1985", "Date of birth: May 12, 1985",
                "Date of birth 1985-05-12", "DOB 1850", "DOB 2031")) {
            String off = found(text);
            OwnLabelRule.partialDateOfBirth(true);
            assertEquals(off, found(text), text);
            OwnLabelRule.partialDateOfBirth(false);
        }
    }

    /** The page with each word at its own place on its line (a page read with word places). */
    private String found(String text) {
        List<TextSpan> spans = new ArrayList<>();
        double top = 0.10;
        double left = 0.08;
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\n') {
                top += 0.03;
                left = 0.08;
                i++;
                continue;
            }
            if (c == ' ') {
                i++;
                continue;
            }
            int start = i;
            while (i < text.length() && text.charAt(i) != ' ' && text.charAt(i) != '\n') i++;
            double width = 0.0075 * (i - start) + 0.004;
            spans.add(new TextSpan(start, i, left, top, width, 0.0139, 0.95));
            left += width + 0.006;
        }
        StringBuilder all = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text, spans))).entities()) {
            if (!"DATE_OF_BIRTH".equals(e.entityType())) continue;
            if (!all.isEmpty()) all.append(' ');
            all.append(e.entityType()).append('=').append(text, e.startOffset(), e.endOffset())
                    .append('@').append(e.confidence());
        }
        return all.toString();
    }
}
