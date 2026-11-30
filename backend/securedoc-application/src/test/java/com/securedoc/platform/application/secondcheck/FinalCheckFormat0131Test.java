package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0131 (D10 final-check): the final check uses detection's format rules, so it stops only on a real value left
 * behind; and a value left on a page a person finished goes back to a person (no longer LV-RED-002). Fake values.
 */
class FinalCheckFormat0131Test {
    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();

    @Test
    void aDateNoOneCanBeBornOnAMaskedCardAndAFailingRoutingNumberAreNoValueLeftBehind() {
        // The ID copy's expiry date read again by OCR, a sender-masked card, a routing number failing its checksum.
        String text = "EXP 12/05/2031\nCard XXXXXXXXXXXX1005\nRouting 123456789";
        FinalPatternCheck.Result result = run(text, List.of(hit(text, "12/05/2031", EntityType.DATE_OF_BIRTH),
                hit(text, "XXXXXXXXXXXX1005", EntityType.CREDIT_CARD_NUMBER),
                hit(text, "123456789", EntityType.BANK_ROUTING_NUMBER)), Set.of(), FinalPatternCheck.Moment.BEFORE_REVIEW);
        assertTrue(result.pagesToCheck().isEmpty(), result.auditDetail());
    }

    @Test
    void aRealDateOfBirthLeftBehindStillHoldsThePage() {
        // 610076137036: detection missed the card's date of birth; the final check must still catch it.
        String text = "DOB 11/17/1990";
        FinalPatternCheck.Result result = run(text, List.of(hit(text, "11/17/1990", EntityType.DATE_OF_BIRTH)),
                Set.of(), FinalPatternCheck.Moment.BEFORE_REVIEW);
        assertEquals(1, result.pagesToCheck().size());
        assertEquals(List.of("DOB"), FinalPatternCheck.kindsOf(result.pagesToCheck().get(0)));
    }

    @Test
    void aValueLeftOnAPageAPersonFinishedGoesBackToAPersonAndIsNamedAsOurDefect() {
        String text = "SSN 518-22-7741";
        FinalPatternCheck.Result result = run(text, List.of(hit(text, "518-22-7741", EntityType.SSN)), Set.of(1),
                FinalPatternCheck.Moment.BEFORE_KEEPING);
        assertEquals(Set.of(1), result.leftOnCheckedPages());
        assertEquals(1, result.pagesToCheck().size(), "back to a person, not a failed document");
        assertEquals(List.of("SSN"), FinalPatternCheck.kindsOf(result.pagesToCheck().get(0)));
    }

    private FinalPatternCheck.Result run(String text, List<SensitiveDataDetectionPort.DetectedEntity> hits,
                                         Set<Integer> seen, FinalPatternCheck.Moment moment) {
        TextExtractionPort reading = (content, mime) -> new TextExtractionPort.TextExtractionOutput(List.of(
                new TextExtractionPort.PageText(1, 612, 792, text, List.of(),
                        TextExtractionPort.ExtractionSource.NATIVE_PDF_TEXT, 1.0)), text.length(), true);
        SensitiveDataDetectionPort rules = pages -> new SensitiveDataDetectionPort.DetectionOutput(hits);
        List<Finding> none = new ArrayList<>();
        return new FinalPatternCheck(reading, rules).run(tenant, document, policy(), () -> InputStream.nullInputStream(),
                List.of(), none, List.of(), seen, List.of(), moment, null);
    }

    private static SensitiveDataDetectionPort.DetectedEntity hit(String text, String value, EntityType type) {
        int start = text.indexOf(value);
        return new SensitiveDataDetectionPort.DetectedEntity(type.name(), 1, start, start + value.length(), 0.9,
                "local-rule-based", "1");
    }

    private TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.CREDIT_CARD_NUMBER, EntityType.BANK_ROUTING_NUMBER), 0.80, ReviewMode.UNCERTAIN_ONLY, true,
                Instant.now());
    }
}
