package com.securedoc.platform.api.policy;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Spent labels: the "DL" at the end of the licence's row owns the licence, so it is not also the line-above label of the
 * phone below (which was covered as a licence). A label that owns a value of its kind on its own row labels no other row;
 * a header row with no value ("Account" over a two-row table) still labels both. Made-up values; kinds and counts
 * asserted.
 */
class SpentLabelTest {
    // Made up for these tests (an ascending-digit pattern, not a real number).
    private static final String MADE_UP_SSN = "234-56-7891";


    @Test
    @DisplayName("the phone under a licence's own 'DL' is not covered as a licence")
    void aLabelOwningAValueOnItsRowLabelsNoOtherRow() {
        String phone = "Applicant Pat Sample\nA1234567 DL\n(555) 555-0142\n";
        assertEquals("[DRIVERS_LICENSE_NUMBER:21]", kinds(phone));
    }

    @Test
    @DisplayName("one 'Account' header over a two-row table still covers both rows")
    void aHeaderWithNoValueOfItsOwnStillLabelsEveryRow() {
        String table = "Account\n551203348817\n448812907315\n";
        assertEquals("[BANK_ACCOUNT_NUMBER:8, BANK_ACCOUNT_NUMBER:21]", kinds(table));
    }

    @Test
    @DisplayName("a number of the label's kind elsewhere in its sentence does not spend it (the SSN is kept)")
    void aNumberElsewhereInTheLabelsSentenceDoesNotSpendIt() {
        String mail = "Hi, I have not received the refund. The claim number you gave me was 418226637. My SSN is\n"
                + MADE_UP_SSN + " if you need it to find me.\n";
        assertEquals("[SSN:90]", kinds(mail));
    }

    private static String kinds(String text) {
        List<DetectedEntity> found = new LocalRuleBasedDetectionAdapter().detect(List.of(new PageInput(1, text, spans(text))))
                .entities();
        return found.stream().filter(e -> !"PHONE_NUMBER".equals(e.entityType()))
                .map(e -> e.entityType() + ":" + e.startOffset()).toList().toString();
    }

    private static List<TextSpan> spans(String text) {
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
        return spans;
    }
}
