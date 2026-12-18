package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.PageRouteRepository;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The final check's readable machine-readable-zone date of birth: with the switch on and the row's words placed, it is
 * held as a date of birth at the row's box (a person's yes covers it), not as a page with no cover; off, or with no word
 * places, a page to check as before. ICAO's made-up specimen row.
 */
class MrzHoldBoxTest {
    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();

    private static final String ROW_1 = "P<UTOERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<";
    private static final String ROW_2 = "L898902C36UTO7408122F1204159ZE184226B<<<<<10";

    /** The two rows as OCR reads them: each one word, with its box. */
    private static TextExtractionPort.PageText passport(boolean placed) {
        String text = "PASSPORT\n" + ROW_1 + "\n" + ROW_2;
        List<TextExtractionPort.TextSpan> spans = new ArrayList<>();
        if (placed) {
            spans.add(new TextExtractionPort.TextSpan(0, 8, 0.10, 0.10, 0.20, 0.03, 0.95));
            int r1 = text.indexOf(ROW_1);
            spans.add(new TextExtractionPort.TextSpan(r1, r1 + ROW_1.length(), 0.10, 0.80, 0.80, 0.03, 0.40));
            int r2 = text.indexOf(ROW_2);
            spans.add(new TextExtractionPort.TextSpan(r2, r2 + ROW_2.length(), 0.10, 0.85, 0.80, 0.03, 0.60));
        }
        return new TextExtractionPort.PageText(1, 612, 792, text, spans, TextExtractionPort.ExtractionSource.OCR, 0.9);
    }

    @Test
    void offTheZoneDateIsAPageToCheckWithNoBox() {
        Finding held = only(run(check(passport(true))));
        assertNull(held.location().boundingBox());
        assertEquals(FinalPatternCheck.MRZ_DATE_READABLE, held.placement().reason());
    }

    @Test
    void onTheZoneDateIsHeldAsADateOfBirthAtItsRowsBox() {
        Finding held = only(run(check(passport(true)).withMrzHoldBox(true)));
        assertEquals(EntityType.DATE_OF_BIRTH, held.entityType());
        assertNotNull(held.location().boundingBox());
        assertEquals(0.85, held.location().boundingBox().top(), 0.01);
        assertEquals(FinalPatternCheck.MRZ_DATE_READABLE, held.placement().reason());
    }

    @Test
    void onWithoutWordPlacesItIsStillAPageToCheck() {
        Finding held = only(run(check(passport(false)).withMrzHoldBox(true)));
        assertNull(held.location().boundingBox());
    }

    @Test
    void theRowsPlaceIsFoundInPiecesToo() {
        String text = "Name\nL898902C3\n6UTO7408\n122F1204159ZE184226B<<<<<10";
        int[] at = MrzDates.place(text);
        assertNotNull(at);
        assertEquals(text.indexOf("L898902C3"), at[0]);
        assertEquals(text.length(), at[1]);
        assertNull(MrzDates.place("L898902C36UTO<<<<<<2F1204159ZE184226B<<<<<10"), "birth covered");
    }

    private static Finding only(FinalPatternCheck.Result result) {
        assertEquals(1, result.pagesToCheck().size());
        return result.pagesToCheck().get(0);
    }

    private FinalPatternCheck.Result run(FinalPatternCheck check) {
        return check.run(tenant, document, policy(), InputStream::nullInputStream, List.of(), new ArrayList<>(),
                List.of(), Set.of(), List.of(), FinalPatternCheck.Moment.BEFORE_KEEPING, null);
    }

    private FinalPatternCheck check(TextExtractionPort.PageText page) {
        TextExtractionPort reading = (content, mime) -> new TextExtractionPort.TextExtractionOutput(List.of(page),
                page.text().length(), true);
        SensitiveDataDetectionPort rules = pages -> new SensitiveDataDetectionPort.DetectionOutput(List.of());
        return new FinalPatternCheck(reading, rules);
    }

    private TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.PASSPORT_NUMBER), 0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
    }
}
