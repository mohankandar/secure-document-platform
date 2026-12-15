package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W10 (ts1w-13's credit application, rounds 20261214-173538 to -183320; design chat 13:58): "HI (DL State)" stood over
 * the home phone, and its "DL" labelled the phone's last seven digits as a licence. With
 * {@code securedoc.detection.label-field-word.enabled} on, a label followed in its cell by its field's word labels no
 * number. The boxes are the page's; the values are made up.
 */
class LabelFieldWordTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);

    @AfterEach
    void off() {
        OwnLabelRule.labelFieldWord(false);
    }

    /** {text, left, top, width, height} per word; rows end with "\n". */
    private static final Object[][] WORDS = {
            {"H12345678", .0866, .3223, .0824, .0128}, {"(DL", .1738, .3223, .0305, .0145}, {"#)", .2080, .3223, .0193, .0136},
            {"\n"},
            {"HI", .0866, .3397, .0203, .0128}, {"(DL", .1134, .3397, .0305, .0149}, {"State)", .1476, .3397, .0540, .0149},
            {"\n"},
            {"(808)", .0882, .3574, .0455, .0157}, {"555-0123", .1385, .3574, .0733, .0136}, {"(Home", .2182, .3583, .0455, .0149},
            {"Phone)", .2674, .3574, .0545, .0145},
            {"\n"}};

    private static PageWords page() {
        StringBuilder text = new StringBuilder();
        List<PageWord> words = new ArrayList<>();
        for (Object[] w : WORDS) {
            String t = (String) w[0];
            if (t.equals("\n")) {
                text.setLength(text.length() - 1);
                text.append('\n');
                continue;
            }
            int start = text.length();
            text.append(t).append(' ');
            words.add(new PageWord(t, start, start + t.length(), (double) w[1], (double) w[2], (double) w[3], (double) w[4], 1.0));
        }
        return PageWords.placed(text.toString(), words);
    }

    private static Outcome licence(String value) {
        PageWords page = page();
        int at = page.text().indexOf(value);
        return OwnLabelRule.evaluate(EntityType.DRIVERS_LICENSE_NUMBER, page, ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    private static Evidence phonePiece() {
        PageWords page = page();
        int at = page.text().indexOf("555-0123");
        return OwnLabelRule.evidence(EntityType.DRIVERS_LICENSE_NUMBER, ValueShape.VALID, page, ValuePlace.ofText(at, at + 8), false);
    }

    @Test
    void offTheStateCaptionLabelsThePhoneAsBefore() {
        Evidence e = phonePiece();
        assertNotNull(e.ownLabel(), e.toString());
        assertTrue(licence("555-0123").covers());
    }

    @Test
    void onTheStateCaptionLabelsNoNumber() {
        OwnLabelRule.labelFieldWord(true);
        Evidence e = phonePiece();
        assertNull(e.ownLabel(), e.toString());
        assertFalse(licence("555-0123").covers());
    }

    @Test
    void onTheTrueLicenceKeepsItsOwnLabel() {
        OwnLabelRule.labelFieldWord(true);
        Outcome o = licence("H12345678");
        assertTrue(o.covers(), o.toString());
        assertEquals("DL", o.labelWords());
    }

    @Test
    void onLicenceClassIsNoLabelForANumber() {
        OwnLabelRule.labelFieldWord(true);
        PageWords page = PageWords.fromText("Licence Class 4471820");
        assertFalse(OwnLabelRule.evaluate(EntityType.DRIVERS_LICENSE_NUMBER, page, ValuePlace.ofText(14, 21), TODAY).covers());
        OwnLabelRule.labelFieldWord(false);
        assertEquals(List.of("Licence", "Class", "4471820"), page.words().stream().map(PageWord::text).toList());
    }

    @Test
    void fieldWordsAreTheirFieldsOnly() {
        assertTrue(OwnLabelRule.FIELD_WORDS.contains("state"));
        assertFalse(OwnLabelRule.FIELD_WORDS.contains("number"));
        assertFalse(OwnLabelRule.FIELD_WORDS.contains("no"));
    }
}
