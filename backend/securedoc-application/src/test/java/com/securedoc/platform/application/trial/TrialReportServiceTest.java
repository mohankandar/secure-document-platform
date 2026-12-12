package com.securedoc.platform.application.trial;

import com.securedoc.platform.application.audit.RequestActorDisplayName;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.EntityTimeZonePort;
import com.securedoc.platform.application.port.out.TenantRepository;
import com.securedoc.platform.application.port.out.TrialReportReadPort;
import com.securedoc.platform.application.review.ReviewReasons;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.application.trial.TrialReportContent.Bucket;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.tenant.Tenant;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0303: the trial report's numbers, from made-up rows (the night kit's bucket cases, task 0299). */
class TrialReportServiceTest {

    private static final Instant START = Instant.parse("2026-12-09T10:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-09T11:00:00Z");

    private final Tenant tenant = Tenant.create("Trial entity", "trial-entity");
    private final AuthenticatedPrincipal principal = AuthenticatedPrincipal.of(ActorId.generate(), tenant.id(),
            "pat@example.test", Set.of("BUSINESS_ADMIN"));
    private final List<AuditRecord> audits = new ArrayList<>();
    private final AtomicReference<TrialReportContent> rendered = new AtomicReference<>();
    private final Fake reads = new Fake();

    /** Made-up rows; nothing here is a value. */
    static final class Fake implements TrialReportReadPort {
        final List<CaseRow> cases = new ArrayList<>();
        final List<RefusedDrop> refused = new ArrayList<>();
        final List<DocumentRow> documents = new ArrayList<>();
        final List<FindingRow> findings = new ArrayList<>();
        final List<CheckRow> checks = new ArrayList<>();
        int severalCases;
        int jobsTwice;
        Instant askedFrom;
        Instant askedTo;

        public List<CaseRow> cases(UUID t, Instant from, Instant to) { askedFrom = from; askedTo = to; return cases; }
        public List<RefusedDrop> refusedDrops(UUID t, Instant from, Instant to) { return refused; }
        public int dropsWithSeveralCases(UUID t, Instant from, Instant to) { return severalCases; }
        public List<DocumentRow> documents(UUID t, Collection<UUID> ids) { return documents; }
        public List<FindingRow> findings(UUID t, Collection<UUID> ids) { return findings; }
        public List<CheckRow> checks(UUID t, Collection<UUID> ids) { return checks; }
        public int stageJobsDoneTwice(UUID t, Collection<UUID> ids) { return jobsTwice; }

        /** A case with {@code docs} documents of 3 pages each; returns its id. */
        UUID add(String status, int docs, int exports, String stopCode, int openJobs, int minute) {
            UUID id = UUID.randomUUID();
            cases.add(new CaseRow(id, status, docs, docs * 3, exports, false, stopCode, openJobs,
                    START.plusSeconds(60L * minute), exports > 0 ? START.plusSeconds(60L * (minute + 10)) : null));
            for (int i = 1; i <= docs; i++) documents.add(new DocumentRow(UUID.randomUUID(), id, i, 3));
            return id;
        }

        UUID document(UUID caseId, int number) {
            return documents.stream().filter(d -> d.packageId().equals(caseId) && d.number() == number).findFirst()
                    .orElseThrow().id();
        }
    }

    private static TrialReportReadPort.FindingRow finding(UUID document, int page, String kind, String status,
                                                          String decidedBy, String detector, String version,
                                                          String reason, String reader) {
        return new TrialReportReadPort.FindingRow(document, page, kind, status, "TEXT", decidedBy, null,
                new ReviewReasons.Waiting(kind, detector, version, reason, reader));
    }

    private TrialReportService service() {
        TenantRepository tenants = new TenantRepository() {
            public Optional<Tenant> findById(TenantId id) { return id.equals(tenant.id()) ? Optional.of(tenant) : Optional.empty(); }
            public Optional<Tenant> findBySlug(String slug) { return Optional.empty(); }
            public List<Tenant> findAll() { return List.of(tenant); }
            public void save(Tenant t) { }
        };
        return new TrialReportService(reads, content -> {
            rendered.set(content);
            return content.toString().getBytes(StandardCharsets.UTF_8);
        }, tenants, new AuditService(audits::add, new RequestActorDisplayName()), EntityTimeZonePort.NONE,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private TrialReportContent create(Integer volume, String hardware) {
        service().create(principal, CorrelationId.generate(),
                new TrialReportService.Request(START, null, "UTC", volume, hardware));
        return rendered.get();
    }

    @Test
    void everyDocumentLandsInOneBucketAsTheNightKitPlacesIt() {
        reads.add("COMPLETED", 2, 1, null, 0, 0);
        reads.add("PENDING_REVIEW", 2, 0, null, 0, 1);
        reads.add("FAILED", 2, 0, "LV-PRC-012", 0, 2);
        reads.add("COMPLETED", 2, 0, null, 0, 3);              // done but never exported: unaccounted
        reads.add("PROCESSING", 1, 0, null, 2, 4);             // still working
        reads.add("CANCELLED", 1, 0, null, 0, 5);              // closed by a person
        reads.add("APPROVED", 1, 0, null, 1, 6);               // an open job: still working
        reads.add("VAULTED", 1, 0, null, 0, 7);                // a state the kit does not place: unaccounted
        reads.refused.add(new TrialReportReadPort.RefusedDrop("REJECTED", "MISSING_REQUIRED_IDENTIFIER"));

        TrialReportContent.Totals t = create(null, null).totals();

        assertEquals(12, t.documentsIn());
        assertEquals(8, t.cases());
        assertEquals(2, t.documents(Bucket.DELIVERED));
        assertEquals(2, t.documents(Bucket.IN_REVIEW));
        assertEquals(2, t.documents(Bucket.STOPPED));
        assertEquals(3, t.documents(Bucket.UNACCOUNTED));
        assertEquals(2, t.documents(Bucket.WORKING));
        assertEquals(1, t.documents(Bucket.CLOSED));
        assertEquals(1, t.refusedDrops());
        int sum = 0;
        for (Bucket b : Bucket.values()) sum += t.documents(b);
        assertEquals(t.documentsIn(), sum, "every document in exactly one bucket");
        assertEquals(List.of(new TrialReportContent.CodeLine("LV-PRC-012", 1, 2)), rendered.get().stopped());
        assertEquals("MISSING_REQUIRED_IDENTIFIER", rendered.get().refused().get(0).code());
    }

    @Test
    void caseStateFollowsTheKitsRules() {
        UUID id = UUID.randomUUID();
        assertEquals(Bucket.DELIVERED, TrialReportService.caseState(row(id, "COMPLETED", 1, null, 0)).bucket());
        assertEquals("COMPLETED without an export record",
                TrialReportService.caseState(row(id, "COMPLETED", 0, null, 0)).code());
        assertEquals(Bucket.IN_REVIEW, TrialReportService.caseState(row(id, "PENDING_FINAL_APPROVAL", 0, null, 0)).bucket());
        assertEquals("no code recorded", TrialReportService.caseState(row(id, "FAILED", 0, null, 0)).code());
        assertEquals("LV-RED-005", TrialReportService.caseState(row(id, "FAILED", 0, "LV-RED-005", 0)).code());
        assertEquals(Bucket.CLOSED, TrialReportService.caseState(row(id, "REJECTED", 0, null, 0)).bucket());
        assertEquals(Bucket.WORKING, TrialReportService.caseState(row(id, "SUBMITTED", 0, null, 0)).bucket());
        assertEquals("status VAULTED", TrialReportService.caseState(row(id, "VAULTED", 0, null, 0)).code());
    }

    private static TrialReportReadPort.CaseRow row(UUID id, String status, int exports, String code, int open) {
        return new TrialReportReadPort.CaseRow(id, status, 1, 1, exports, false, code, open, START, null);
    }

    @Test
    void doublesAreCounted() {
        reads.cases.add(new TrialReportReadPort.CaseRow(UUID.randomUUID(), "COMPLETED", 1, 1, 2, true, null, 0, START,
                START.plusSeconds(60)));
        reads.severalCases = 1;
        reads.jobsTwice = 2;
        List<String> doubles = create(null, null).totals().doubles();
        assertEquals(List.of("case 1: an export cycle recorded twice", "1 drop made more than one case",
                "2 stage jobs done twice"), doubles);
    }

    @Test
    void pagesThatNeedAPersonSplitIntoUnreadableAndNotDecidedAlone() {
        UUID review = reads.add("IN_REVIEW", 2, 0, null, 0, 0);
        UUID fieldOnly = reads.add("PENDING_REVIEW", 1, 0, null, 0, 1);
        UUID delivered = reads.add("COMPLETED", 1, 1, null, 0, 2);
        UUID d1 = reads.document(review, 1);
        UUID d2 = reads.document(review, 2);
        // Page 1: only "cannot be read" causes (two items): unreadable.
        reads.findings.add(finding(d1, 1, "UNREAD_PAGE", "DETECTED", null, "vision-page-check", "TEXT_NOT_READABLE",
                "TEXT_NOT_READABLE", "PAGE_CHECK"));
        reads.findings.add(finding(d1, 1, "UNREAD_PAGE", "DETECTED", null, "final-check", "UNREAD", null, null));
        // Page 2: unreadable cause and an unsure date of birth: not decided alone.
        reads.findings.add(finding(d1, 2, "UNREAD_PAGE", "DETECTED", null, "vision-page-check", "READ_IN_PART",
                "READ_IN_PART", "PAGE_CHECK"));
        reads.findings.add(finding(d1, 2, "DATE_OF_BIRTH", "DETECTED", null, "local", "1", null, "PDF_TEXT"));
        // Document 2, page 3: the second check found a card number; a model said nothing on a long page.
        reads.findings.add(finding(d2, 3, "UNREAD_PAGE", "DETECTED", null, "second-check", "CREDIT_CARD_NUMBER", null, null));
        reads.findings.add(finding(d2, 3, "UNREAD_PAGE", "DETECTED", null, "ai-page-check", "AI_EMPTY_ON_LONG_PAGE",
                "AI_EMPTY_ON_LONG_PAGE", "PAGE_CHECK"));
        // Decided items and the delivered case's items are not pages for a person.
        reads.findings.add(finding(d1, 3, "SSN", "REDACTED", "AUTO:CONFIDENCE_POLICY", "local", "1", null, "PDF_TEXT"));
        reads.findings.add(finding(reads.document(delivered, 1), 1, "SSN", "DETECTED", null, "local", "1", null, "PDF_TEXT"));

        TrialReportContent.Pages p = create(null, null).pages();

        assertEquals(3, p.needingAPerson());
        assertEquals(1, p.unreadable());
        assertEquals(2, p.notDecidedAlone());
        assertEquals(1, p.casesHeldByFieldCheckOnly(), "a case in Review with no page waits for its field check");
        assertEquals(List.of("FINAL_CHECK:UNREAD", "PAGE_CHECK:TEXT_NOT_READABLE"), p.lines().get(0).reasons());
        assertTrue(p.lines().get(0).unreadable());
        assertFalse(p.lines().get(1).unreadable());
        assertEquals(1, p.lines().get(2).caseNumber());
        assertEquals(2, p.lines().get(2).documentNumber());
        assertEquals(List.of("PAGE_CHECK:AI_EMPTY_ON_LONG_PAGE", "SECOND_CHECK:CREDIT_CARD_NUMBER"),
                p.lines().get(2).reasons());
        assertEquals(6, p.reasons().stream().mapToInt(TrialReportContent.ReasonCount::pages).sum(),
                "a page counts once under each of its reasons");
        assertTrue(fieldOnly != null);
    }

    @Test
    void aCaseIsTrueReviewOnlyWhenEveryWaitingPageIsOneNoOneCanRead() {
        // Owner 10 Dec 09:42 (principle 0): true review only for pages no one can read; the rest is system review.
        UUID unreadOnly = reads.add("IN_REVIEW", 1, 0, null, 0, 0);
        UUID mixed = reads.add("IN_REVIEW", 1, 0, null, 0, 1);
        reads.add("PENDING_REVIEW", 1, 0, null, 0, 2);
        reads.add("COMPLETED", 1, 1, null, 0, 3);
        reads.findings.add(finding(reads.document(unreadOnly, 1), 1, "UNREAD_PAGE", "DETECTED", null,
                "vision-page-check", "TEXT_NOT_READABLE", "TEXT_NOT_READABLE", "PAGE_CHECK"));
        UUID m = reads.document(mixed, 1);
        reads.findings.add(finding(m, 1, "UNREAD_PAGE", "DETECTED", null, "final-check", "UNREAD", null, null));
        reads.findings.add(finding(m, 2, "SSN", "DETECTED", null, "local", "1", null, "PDF_TEXT"));

        TrialReportContent content = create(null, null);
        TrialReportContent.Pages p = content.pages();

        assertEquals(1, p.casesTrueReview(), "only the case whose one waiting page cannot be read");
        assertEquals(2, p.casesSystemReview(), "a readable page waiting, or the fields' check alone");
        assertEquals(500.0, p.systemReviewsPer1000(content.totals().cases()));
        assertEquals(null, p.systemReviewsPer1000(0));
        assertTrue(audits.get(audits.size() - 1).detail().contains("systemReview=2, trueReview=1"),
                audits.get(audits.size() - 1).detail());
    }

    @Test
    void kindsCountWhoCoveredWhatAndTheChecksOfTheDeliveredFiles() {
        UUID delivered = reads.add("COMPLETED", 2, 1, null, 0, 0);
        UUID d1 = reads.document(delivered, 1);
        UUID d2 = reads.document(delivered, 2);
        String person = UUID.randomUUID().toString();
        reads.findings.add(finding(d1, 1, "SSN", "REDACTED", "AUTO:CONFIDENCE_POLICY", "local", "1", null, "PDF_TEXT"));
        reads.findings.add(finding(d1, 2, "SSN", "CONFIRMED", person, "local", "1", null, "PDF_TEXT"));
        reads.findings.add(finding(d2, 1, "SSN", "DISMISSED", person, "local", "1", null, "PDF_TEXT"));
        reads.findings.add(finding(d2, 1, "PERSON_NAME", "DISMISSED", "AUTO:KIND_OFF", "local", "1", null, "PDF_TEXT"));
        reads.findings.add(finding(d2, 2, "UNREAD_PAGE", "CONFIRMED", person, "vision-page-check", "UNREAD", "UNREAD", "PAGE_CHECK"));
        reads.checks.add(new TrialReportReadPort.CheckRow(d1, "DOCUMENT_REDACTION_VERIFIED", "SUCCESS", "Redaction verified: pages=3"));
        reads.checks.add(new TrialReportReadPort.CheckRow(d2, "DOCUMENT_REDACTION_VERIFIED", "FAILURE", "code=LV-RED-005"));
        reads.checks.add(new TrialReportReadPort.CheckRow(d2, "DOCUMENT_REDACTION_VERIFIED", "SUCCESS", "Redaction verified: pages=3"));
        reads.checks.add(new TrialReportReadPort.CheckRow(d1, "DOCUMENT_FINAL_CHECK", "SUCCESS",
                "Before review: Final check: pages=3, checkedByAPersonBefore=0, pagesToCheck=1, found=[p2:SSN], readAgain=0"));
        reads.checks.add(new TrialReportReadPort.CheckRow(d2, "DOCUMENT_FINAL_CHECK", "SUCCESS",
                "Final check: pages=3, checkedByAPersonBefore=1, pagesToCheck=0, readAgain=0"));

        TrialReportContent c = create(null, null);

        TrialReportContent.KindLine ssn = c.kinds().stream().filter(k -> k.kind().equals("SSN")).findFirst().orElseThrow();
        assertEquals(new TrialReportContent.KindLine("SSN", 3, 1, 1, 1, 0, 0), ssn);
        TrialReportContent.KindLine name = c.kinds().stream().filter(k -> k.kind().equals("PERSON_NAME")).findFirst().orElseThrow();
        assertEquals(1, name.notCoveredAutomatically());
        assertTrue(c.kinds().stream().noneMatch(k -> k.kind().equals("UNREAD_PAGE")), "a page check is not an item found");
        assertEquals(2, c.totals().itemsCovered());
        assertEquals(0, c.totals().deliveredWithoutAPerson(), "a person decided items in the delivered case");
        assertEquals(new TrialReportContent.Checks(2, 2, 0, 2, 0, 0, 1), c.checks(),
                "verified on a later try counts as verified; the final check sent one page to a person");
        assertEquals(2, c.delivered().size());
        assertEquals(2, c.delivered().get(0).items().size());
        assertEquals("AUTOMATIC", c.delivered().get(0).items().get(0).decidedBy());
        assertEquals("PERSON", c.delivered().get(0).items().get(1).decidedBy());
    }

    @Test
    void speedAndTheEstimateAtTheCustomersVolume() {
        reads.add("COMPLETED", 50, 1, null, 0, 0);   // in at 10:00, out at 10:10
        reads.add("COMPLETED", 50, 1, null, 0, 10);  // in at 10:10, out at 10:20
        UUID review = reads.add("IN_REVIEW", 100, 0, null, 0, 5);
        reads.findings.add(finding(reads.document(review, 1), 1, "UNREAD_PAGE", "DETECTED", null, "vision-page-check",
                "UNREAD", "UNREAD", "PAGE_CHECK"));
        reads.findings.add(finding(reads.document(review, 2), 1, "SSN", "DETECTED", null, "local", "1", null, "PDF_TEXT"));

        TrialReportContent.Speed s = create(20_000, "8 cores, 32 GB, no graphics card").speed();

        assertEquals(START, s.firstIn());
        assertEquals(START.plusSeconds(20 * 60), s.lastOut());
        assertEquals(10.0, s.minutesPer100Documents(), 1e-9, "20 minutes for 200 documents");
        TrialReportContent.Estimate e = s.atVolume();
        assertEquals(20_000, e.monthlyDocuments());
        assertEquals(10.0 * 200 / 60.0, e.machineHours(), 1e-9);
        assertEquals(200, e.pagesForAPerson(), "2 pages in 200 documents");
        assertEquals(100, e.unreadablePages());
        assertEquals("8 cores, 32 GB, no graphics card", rendered.get().hardware());
    }

    @Test
    void aPeriodWithNothingDeliveredHasNoSpeedAndSaysWhatStillWorks() {
        reads.add("PROCESSING", 3, 0, null, 3, 0);
        TrialReportContent c = create(1000, null);
        assertNull(c.speed().minutesPer100Documents());
        assertNull(c.speed().atVolume());
        assertEquals(3, c.totals().documents(Bucket.WORKING));
        assertEquals(new TrialReportContent.Checks(0, 0, 0, 0, 0, 0, 0), c.checks());
    }

    @Test
    void theReportIsAuditedWithCountsAndTheFileChecksumOnly() {
        reads.add("COMPLETED", 2, 1, null, 0, 0);
        TrialReportService.CreatedReport report = service().create(principal, CorrelationId.generate(),
                new TrialReportService.Request(START, null, null, null, null));
        assertEquals(START, reads.askedFrom);
        assertEquals(NOW, reads.askedTo, "no end: up to now");
        assertEquals("trial-report-trial-entity-2026-12-09.pdf", report.fileName());
        AuditRecord audit = audits.get(audits.size() - 1);
        assertEquals(AuditAction.TRIAL_REPORT_CREATED, audit.action());
        assertEquals("period=" + START + ".." + NOW + ", cases=1, documents=2, delivered=2, in_review=0, stopped=0, "
                + "closed=0, working=0, unaccounted=0, refusedDrops=0, doubles=0, systemReview=0, trueReview=0, fileSha256="
                + report.fileSha256(), audit.detail());
    }

    /** Made-up values planted in every text a row can carry; none may reach the report or its audit row. */
    private static final List<String> PLANTED = List.of("123-45-6789", "4111111111111111", "Jane Borrower",
            "contract-77881", "statement.pdf");

    @Test
    void noValueFileNameOrNameFromARowReachesTheReport() {
        reads.add("FAILED", 1, 0, "LV-RED-005 value=123-45-6789", 0, 0);
        UUID delivered = reads.add("COMPLETED", 1, 1, null, 0, 1);
        UUID review = reads.add("IN_REVIEW", 1, 0, null, 0, 2);
        reads.refused.add(new TrialReportReadPort.RefusedDrop("REJECTED", "statement.pdf missing"));
        UUID d = reads.document(delivered, 1);
        reads.findings.add(new TrialReportReadPort.FindingRow(d, 1, "SSN", "CONFIRMED", "TEXT+Jane Borrower",
                UUID.randomUUID().toString(), "contract-77881", new ReviewReasons.Waiting("SSN", "x", "1", null, null)));
        reads.findings.add(new TrialReportReadPort.FindingRow(reads.document(review, 1), 2, "4111111111111111",
                "DETECTED", null, null, null, new ReviewReasons.Waiting("SSN", "x", "1", "Jane Borrower", "OCR")));
        reads.checks.add(new TrialReportReadPort.CheckRow(d, "DOCUMENT_FINAL_CHECK", "SUCCESS",
                "Final check: pages=1, pagesToCheck=0, value=123-45-6789 statement.pdf"));

        TrialReportContent c = create(100, null);
        String all = c.toString() + audits;
        for (String planted : PLANTED) assertFalse(all.contains(planted), planted + " reached the report");
        assertEquals("unknown code", c.stopped().get(0).code());
        assertEquals("unknown code", c.refused().get(0).code());
        assertNull(c.delivered().get(0).items().get(0).foundBy());
        assertNull(c.delivered().get(0).items().get(0).heldReason());
        assertEquals(List.of("PERSON:SSN"), c.pages().lines().get(0).reasons());
    }

    @Test
    void aBadRequestIsRefusedAndRecordedByCategory() {
        TrialReportService s = service();
        CorrelationId id = CorrelationId.generate();
        assertThrows(ValidationException.class, () -> s.create(principal, id, null));
        assertThrows(ValidationException.class, () -> s.create(principal, id,
                new TrialReportService.Request(null, null, null, null, null)));
        assertThrows(ValidationException.class, () -> s.create(principal, id,
                new TrialReportService.Request(NOW, START, null, null, null)));
        assertThrows(ValidationException.class, () -> s.create(principal, id,
                new TrialReportService.Request(START.minusSeconds(40L * 24 * 3600), null, null, null, null)));
        assertThrows(ValidationException.class, () -> s.create(principal, id,
                new TrialReportService.Request(START, null, null, 0, null)));
        assertThrows(ValidationException.class, () -> s.create(principal, id,
                new TrialReportService.Request(START, null, null, null, "<script>")));
        assertThrows(ValidationException.class, () -> s.create(principal, id,
                new TrialReportService.Request(START, null, null, null, "x".repeat(121))));
        assertEquals(7, audits.size());
        for (AuditRecord a : audits) {
            assertEquals(AuditAction.TRIAL_REPORT_CREATED, a.action());
            assertTrue(a.detail().contains("failure=VALIDATION"), a.detail());
            assertFalse(a.detail().contains("<script>"));
        }
    }
}
