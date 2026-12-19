package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
 * An ID number of a format the shape rules don't know (a licence from outside the US), read alike by the picture model
 * and in its box, goes to a person and is never dropped; a card's field code before the number is set aside in the
 * comparison. Made-up values.
 */
class IdTwoReadersTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    /** A non-US licence number: no US state's format. */
    private static final String NUMBER = "PARKE612049JD7AB";

    private record W(String text, double left, double top) { }

    private static PageText page(W... words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        double lastTop = -1;
        for (W w : words) {
            if (text.length() > 0) text.append(Math.abs(w.top() - lastTop) > 0.004 ? '\n' : ' ');
            int start = text.length();
            text.append(w.text());
            spans.add(new TextSpan(start, text.length(), w.left(), w.top(), 0.0075 * w.text().length(), 0.012, 0.96));
            lastTop = w.top();
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.95);
    }

    /** A licence card: the name rows, then field 5 with the number, no label the rules know. */
    private static PageText card(String number) {
        return page(new W("1.", 0.40, 0.30), new W("PARKER", 0.42, 0.30),
                new W("2.", 0.40, 0.33), new W("JORDAN", 0.42, 0.33),
                new W("5", 0.40, 0.42), new W(number, 0.42, 0.42));
    }

    /** The model's box over field 5: the code and the number. */
    private static final BoundingBox BOX = BoundingBox.of(0.395, 0.415, 0.15, 0.022);

    private static VisionPageResult.Item read(String text) {
        return new VisionPageResult.Item(Kind.GOVERNMENT_ID, BOX, false, text, null);
    }

    private static VisionFindings.Decision decide(PageText page, String modelRead) {
        return VisionFindings.decide(EntityType.DRIVERS_LICENSE_NUMBER, BOX, page, false, TODAY,
                com.securedoc.platform.application.detection.ownlabel.OwnLabelRule.LastFour.OFF, read(modelRead));
    }

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        IdTwoReaders.on(false);
    }

    @AfterEach
    void backToDefault() {
        IdTwoReaders.on(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.ID_TWO_READERS_DEFAULT));
    }

    @Test
    void offTheNumberIsDroppedAsBefore() {
        assertNull(decide(card(NUMBER), NUMBER));
    }

    @Test
    void readAlikeByTheModelAndInItsBoxItGoesToAPerson() {
        IdTwoReaders.on(true);
        VisionFindings.Decision decision = decide(card(NUMBER), "5 " + NUMBER);
        assertNotNull(decision);
        assertEquals(ReasonCode.SHAPE_NOT_VALID.name(), decision.reason());
    }

    @Test
    void aModelReadingOfOtherCharactersIsStillDropped() {
        IdTwoReaders.on(true);
        assertNull(decide(card(NUMBER), "PARKE612049JD7AC"));
    }

    @Test
    void readAlikeWithLookAlikesItStillAgrees() {
        IdTwoReaders.on(true);
        assertNotNull(decide(card(NUMBER), "PARKE6I2O49JD7AB"));
    }

    @Test
    void aFieldCodeIsSetAsideOnlyWithANumberLeft() {
        assertTrue(IdTwoReaders.readings("5" + NUMBER).contains(NUMBER));
        assertTrue(IdTwoReaders.readings("4DD1234567").contains("D1234567"));
        assertTrue(IdTwoReaders.readings("121234567").contains("1234567"));
        assertEquals(java.util.Set.of("1234567", "234567"), IdTwoReaders.readings("1234567"));
        assertEquals(java.util.Set.of("123456"), IdTwoReaders.readings("123456"));
    }

    @Test
    void agreementNeedsTheSwitchAnIdKindSixCharactersAndADigit() {
        assertFalse(IdTwoReaders.agree(EntityType.DRIVERS_LICENSE_NUMBER, NUMBER, NUMBER));
        IdTwoReaders.on(true);
        assertTrue(IdTwoReaders.agree(EntityType.DRIVERS_LICENSE_NUMBER, NUMBER, "5 " + NUMBER));
        assertTrue(IdTwoReaders.agree(EntityType.DRIVERS_LICENSE_NUMBER, "5 " + NUMBER, "5" + NUMBER));
        assertTrue(IdTwoReaders.agree(EntityType.DRIVERS_LICENSE_NUMBER, "4d " + NUMBER, NUMBER));
        assertTrue(IdTwoReaders.agree(EntityType.PASSPORT_NUMBER, "X1234567", "X 1234567"));
        assertTrue(IdTwoReaders.agree(EntityType.NATIONAL_ID_NUMBER, "AB12345", "AB-12345"));
        assertFalse(IdTwoReaders.agree(EntityType.BANK_ACCOUNT_NUMBER, "123456789", "123456789"));
        assertFalse(IdTwoReaders.agree(EntityType.DRIVERS_LICENSE_NUMBER, "A1234", "A1234"));
        assertFalse(IdTwoReaders.agree(EntityType.DRIVERS_LICENSE_NUMBER, "ABCDEFGH", "ABCDEFGH"));
    }
}
