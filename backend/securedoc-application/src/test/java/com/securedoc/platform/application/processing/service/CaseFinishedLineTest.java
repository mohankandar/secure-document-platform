package com.securedoc.platform.application.processing.service;

import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import com.securedoc.platform.domain.vo.Confidence;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0152: the CASE_FINISHED line: outcome, counts, times, Review reasons as codes, never values. */
class CaseFinishedLineTest {

    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();

    @Test
    void theOutcomeIsNamedOnlyWhenTheCaseLeavesProcessing() {
        assertEquals("REVIEW", CaseFinishedLine.outcome(PackageStatus.PROCESSING, PackageStatus.PENDING_REVIEW));
        assertEquals("EXPORTED", CaseFinishedLine.outcome(PackageStatus.PROCESSING, PackageStatus.COMPLETED));
        assertEquals("APPROVAL", CaseFinishedLine.outcome(PackageStatus.PROCESSING, PackageStatus.PENDING_FINAL_APPROVAL));
        assertEquals("STOPPED", CaseFinishedLine.outcome(PackageStatus.PROCESSING, PackageStatus.FAILED));
        assertNull(CaseFinishedLine.outcome(PackageStatus.PROCESSING, PackageStatus.PROCESSING));
        assertNull(CaseFinishedLine.outcome(PackageStatus.IN_REVIEW, PackageStatus.PROCESSING), "entering is not leaving");
        assertNull(CaseFinishedLine.outcome(PackageStatus.PENDING_REVIEW, PackageStatus.FAILED), "not from processing");
    }

    @Test
    void reviewReasonsAreCodesFromTheFindingsThatWaitForAPerson() {
        List<Finding> waiting = new ArrayList<>();
        waiting.add(finding(EntityType.BANK_ACCOUNT_NUMBER, DetectorSource.of("local-rule-based", "1.9.0"),
                FindingPlacement.automatic(FindingPlacement.Reader.PDF_TEXT, FindingPlacement.Method.PATTERN,
                        FindingPlacement.How.READER_WORDS)));
        waiting.add(finding(EntityType.SSN, DetectorSource.of("vision", "vision-prompt-v2"),
                FindingPlacement.automatic(FindingPlacement.Reader.VISION, FindingPlacement.Method.AI_MODEL,
                        FindingPlacement.How.MODEL_BOX)));
        waiting.add(finding(EntityType.UNREAD_PAGE, DetectorSource.of("final-check", "SSN,UNREAD"), null));
        waiting.add(finding(EntityType.UNREAD_PAGE, DetectorSource.of("vision-page-check", "GROUP_INCOMPLETE"),
                FindingPlacement.forPerson(FindingPlacement.Reader.PAGE_CHECK, FindingPlacement.Method.CHECK,
                        FindingPlacement.How.PAGE, "GROUP_INCOMPLETE")));
        waiting.add(finding(EntityType.DATE_OF_BIRTH, DetectorSource.of("ocr", "1"),
                FindingPlacement.forPerson(FindingPlacement.Reader.OCR, FindingPlacement.Method.PATTERN,
                        FindingPlacement.How.NONE, FindingPlacement.NO_PLACE)));
        waiting.add(finding(EntityType.SSN, DetectorSource.of("x", "1"),
                FindingPlacement.forPerson(FindingPlacement.Reader.OCR, FindingPlacement.Method.PATTERN,
                        FindingPlacement.How.NONE, "free text 123-45-6789")));

        assertEquals(List.of("FINAL_CHECK:SSN", "FINAL_CHECK:UNREAD", "LOW_CONFIDENCE:BANK_ACCOUNT_NUMBER",
                        "NO_PLACE_FOUND:DATE_OF_BIRTH", "PAGE_CHECK:GROUP_INCOMPLETE", "PERSON:SSN", "VISION_SCORE:SSN"),
                CaseFinishedLine.reviewReasons(waiting, false));
        assertEquals(List.of("FIELD_CHECK"), CaseFinishedLine.reviewReasons(List.of(), true),
                "nothing waits but the case does: the case field check holds it");
        assertEquals(List.of(), CaseFinishedLine.reviewReasons(List.of(), false));
    }

    @Test
    void theLineHasCountsTimesAndCodesOnly() {
        PackageId pkg = PackageId.generate();
        String review = CaseFinishedLine.line(pkg, "REVIEW", 2, 7,
                Map.of(PipelineStage.TEXT, new CaseTimings.Spent(120, 3400), PipelineStage.FIND, new CaseTimings.Spent(10, 900)),
                List.of("LOW_CONFIDENCE:SSN"), null, null);
        assertEquals("CASE_FINISHED case=" + pkg.value() + " outcome=REVIEW documents=2 pages=7"
                + " time=TEXT:wait=120ms/work=3400ms,FIND:wait=10ms/work=900ms reasons=LOW_CONFIDENCE:SSN", review);

        String stopped = CaseFinishedLine.line(pkg, "STOPPED", 1, 3, Map.of(), List.of(), "LV-SYS-017", "R-01JD21");
        assertTrue(stopped.endsWith("outcome=STOPPED documents=1 pages=3 time=not-on-this-server code=LV-SYS-017 ref=R-01JD21"),
                stopped);
        String odd = CaseFinishedLine.line(pkg, "STOPPED", 1, 3, Map.of(), List.of(), "drop table", "R 1 <x>");
        assertTrue(odd.endsWith("code=unknown ref=none"), odd);
        assertFalse(odd.contains("drop") || odd.contains("<x>"));
    }

    @Test
    void timingsAreTakenOnceAndBounded() {
        CaseTimings timings = new CaseTimings();
        PackageId pkg = PackageId.generate();
        Instant t = Instant.parse("2026-12-01T00:00:00Z");
        timings.record(pkg, PipelineStage.TEXT, t, t.plusMillis(100), t.plusMillis(600));
        timings.record(pkg, PipelineStage.TEXT, t.plusMillis(600), t.plusMillis(650), t.plusMillis(700));
        assertEquals(Map.of(PipelineStage.TEXT, new CaseTimings.Spent(150, 550)), timings.take(pkg));
        assertEquals(Map.of(), timings.take(pkg), "taken once");
        for (int i = 0; i < CaseTimings.MAX_CASES + 10; i++) {
            timings.record(PackageId.generate(), PipelineStage.FIND, t, t, t.plusMillis(1));
        }
        PackageId first = PackageId.generate();
        timings.record(first, PipelineStage.FIND, t, t, t.plusMillis(1));
        assertEquals(1, timings.take(first).size(), "the newest is kept, the oldest dropped");
    }

    private Finding finding(EntityType type, DetectorSource source, FindingPlacement placement) {
        Finding finding = Finding.create(tenant, document, type, FindingLocation.unlocated(1), Confidence.of(0.5), source);
        if (placement != null) finding.applyPlacement(placement);
        return finding;
    }
}
