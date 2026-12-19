package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A field's caption ("Date of Birth" alone on its line) whose value no reader read (fax noise over it) goes to a person
 * at the place under the caption, with the switch on; a value read under it or beside it, a delimiter, or a finding of
 * the kind on the page: as before. Made-up names and dates.
 */
class CaptionValueNotReadTest {

    private final OcrSensitiveFieldSafetyPolicy policy = new OcrSensitiveFieldSafetyPolicy();

    /** One word at (left, top), 0.012 high. */
    private record W(String text, double left, double top) { }

    private static PageText page(W... words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        double lastTop = -1;
        for (W w : words) {
            if (text.length() > 0) text.append(Math.abs(w.top() - lastTop) > 0.004 ? '\n' : ' ');
            int start = text.length();
            text.append(w.text());
            spans.add(new TextSpan(start, text.length(), w.left(), w.top(), 0.01 * w.text().length(), 0.012, 0.99));
            lastTop = w.top();
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.99);
    }

    /** The fax form: title, owner, name, then the birth caption and nothing read after it. */
    private static List<W> fax() {
        return new ArrayList<>(List.of(new W("FAX", 0.09, 0.07), new W("OWNER", 0.17, 0.07), new W("UPDATE", 0.29, 0.07),
                new W("Owner", 0.09, 0.12), new W("Jane", 0.09, 0.14), new W("Sample", 0.15, 0.14),
                new W("Date", 0.09, 0.19), new W("of", 0.14, 0.19), new W("Birth", 0.16, 0.19)));
    }

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        OcrSensitiveFieldSafetyPolicy.captionValueNotRead(false);
    }

    @AfterEach
    void backToDefault() {
        OcrSensitiveFieldSafetyPolicy.captionValueNotRead(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.CAPTION_VALUE_NOT_READ_DEFAULT));
    }

    private OcrSensitiveFieldSafetyPolicy.Evaluation evaluate(PageText page, List<DetectedEntity> existing) {
        return policy.evaluate(Map.of(1, page), existing, Set.of(EntityType.DATE_OF_BIRTH, EntityType.SSN));
    }

    @Test
    void offNothingIsRaised() {
        assertEquals(List.of(), evaluate(page(fax().toArray(W[]::new)), List.of()).reviewSignals());
    }

    @Test
    void onTheCaptionWithNoValueReadGoesToAPersonUnderTheCaption() {
        OcrSensitiveFieldSafetyPolicy.captionValueNotRead(true);
        var signals = evaluate(page(fax().toArray(W[]::new)), List.of()).reviewSignals();
        assertEquals(1, signals.size());
        assertEquals(EntityType.DATE_OF_BIRTH, signals.get(0).entityType());
        var box = signals.get(0).marks();
        assertNotNull(box);
        assertEquals(0.09, box.left(), 0.005);
        assertEquals(0.202, box.top(), 0.005);
        assertTrue(box.width() >= OcrSensitiveFieldSafetyPolicy.CAPTION_VALUE_MIN_WIDTH);
    }

    @Test
    void onAValueReadUnderOrBesideTheCaptionRaisesNothingNew() {
        OcrSensitiveFieldSafetyPolicy.captionValueNotRead(true);
        List<W> under = fax();
        under.add(new W("March", 0.09, 0.21));
        assertEquals(List.of(), evaluate(page(under.toArray(W[]::new)), List.of()).reviewSignals());
        List<W> beside = fax();
        beside.add(new W("unknown", 0.30, 0.19));
        assertEquals(List.of(), evaluate(page(beside.toArray(W[]::new)), List.of()).reviewSignals(),
                "a word on the caption's row: not a caption line");
    }

    @Test
    void onADateOfBirthFoundOnThePageRaisesNothingNew() {
        OcrSensitiveFieldSafetyPolicy.captionValueNotRead(true);
        DetectedEntity found = new DetectedEntity("DATE_OF_BIRTH", 1, 0, 3, 0.95, "rules", "1");
        assertEquals(List.of(), evaluate(page(fax().toArray(W[]::new)), List.of(found)).reviewSignals());
    }
}
