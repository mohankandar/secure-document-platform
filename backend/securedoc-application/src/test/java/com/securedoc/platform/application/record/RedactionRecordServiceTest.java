package com.securedoc.platform.application.record;

import com.securedoc.platform.application.audit.query.AuditRecordFilter;
import com.securedoc.platform.application.audit.query.AuditRecordSummary;
import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.port.out.AuditPort;
import com.securedoc.platform.application.port.out.AuditQueryPort;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.RedactionRecordRepository;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.Confidence;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0294 (R7): the redaction record holds what was decided and checked, never a value, and is written once. */
class RedactionRecordServiceTest {

    private static final TenantId TENANT = TenantId.generate();
    private static final PackageId CASE = PackageId.generate();
    private static final DocumentId DOC = DocumentId.generate();
    private static final ActorId REVIEWER = ActorId.generate();
    private static final Instant DELIVERED = Instant.parse("2026-12-08T23:00:00Z");
    /** Made-up values planted in audit text; none may reach the record. */
    private static final List<String> PLANTED = List.of("123-45-6789", "123456789", "4111111111111111", "Jane Borrower",
            "contract-77881");

    private static Finding finding(EntityType type, int page, DetectionPath path) {
        return Finding.create(TENANT, DOC, type, FindingLocation.withBounds(page, 0, 0,
                        FindingLocation.BoundingBox.of(0.1, 0.1 * page, 0.2, 0.03)), Confidence.of(0.9),
                DetectorSource.of("pattern-ssn", "1"), FindingOrigin.of(path, List.of()));
    }

    private static List<Finding> findings() {
        Finding auto = finding(EntityType.SSN, 1, DetectionPath.TEXT);
        auto.confirmAutomatically("CONFIDENCE_POLICY", "Auto-confirmed by tenant confidence policy");
        auto.markRedacted(Finding.SYSTEM);
        Finding held = finding(EntityType.DATE_OF_BIRTH, 2, DetectionPath.VISION);
        held.noteHeldReason("LOW_CONFIDENCE");
        held.confirm(REVIEWER, "ok");
        Finding dismissed = finding(EntityType.SSN, 2, DetectionPath.TEXT);
        dismissed.noteHeldReason("POLICY_REVIEW");
        dismissed.dismiss(REVIEWER, "not an SSN");
        // Decided before task 0294: read back with no decision.
        Finding old = Finding.reconstitute(com.securedoc.platform.domain.identity.FindingId.generate(), TENANT, DOC,
                EntityType.PHONE_NUMBER, FindingLocation.withBounds(3, 0, 0, FindingLocation.BoundingBox.of(0.1, 0.1, 0.1, 0.02)),
                Confidence.of(0.9), DetectorSource.of("p", "1"), Instant.now(),
                com.securedoc.platform.domain.finding.FindingStatus.REDACTED, List.of(), Instant.now());
        return List.of(auto, held, dismissed, old);
    }

    private static AuditRecordSummary row(String actor, String action, String resourceId, String detail, String name) {
        return new AuditRecordSummary(UUID.randomUUID().toString(), actor, action, "Document", resourceId, "SUCCESS",
                null, detail, DELIVERED.minusSeconds(60), name, CASE.toString());
    }

    private static List<AuditRecordSummary> caseRows() {
        String system = Finding.SYSTEM.value().toString();
        return List.of(
                row(REVIEWER.value().toString(), "FINDING_CONFIRMED", UUID.randomUUID().toString(),
                        "Finding confirmed: type=DATE_OF_BIRTH", "Rita Reviewer"),
                row(REVIEWER.value().toString(), "REVIEW_PAGE_FINISHED", DOC.toString(),
                        "Page finished in review: document=" + DOC + ", page=2, covered=1", "Rita Reviewer"),
                row(system, "DOCUMENT_REDACTION_VERIFIED", DOC.toString(),
                        "Redaction verified: pages=3, expectedRedactions=2, coveredRedactions=2, redactedPagesText=OCR_LAYER,"
                                + " valuesChecked=2, value=123-45-6789, ssn=123456789, card=4111111111111111,"
                                + " borrower=Jane Borrower, contract=contract-77881", null),
                row(system, "DOCUMENT_FINAL_CHECK", DOC.toString(),
                        "Final check: pages=3, checkedByAPersonBefore=1, pagesToCheck=0, readAgain=0", null),
                // Another document's check is not this document's.
                row(system, "DOCUMENT_SECOND_CHECK", UUID.randomUUID().toString(), "Second check: pages=9", null));
    }

    private static RedactionRecord built() {
        return RedactionRecordService.build(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED,
                new RedactionRecordService.Delivered(DOC, 3, new Checksum("SHA-256", "ab".repeat(32)), 1234L),
                findings(), caseRows(), DELIVERED);
    }

    @Test
    void task0318_anItemCarriesItsEvidenceAndTheReason() {
        List<Finding> found = new java.util.ArrayList<>(findings());
        found.get(0).applyEvidence(com.securedoc.platform.domain.finding.CandidateEvidence.UNKNOWN
                .withWordsFor(com.securedoc.platform.domain.finding.CandidateEvidence.WordsFor.OWN)
                .withProof(com.securedoc.platform.domain.finding.CandidateEvidence.Proof.PASSED, "ssn-rules"));
        String body = RedactionRecordService.build(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED,
                new RedactionRecordService.Delivered(DOC, 3, new Checksum("SHA-256", "ab".repeat(32)), 1234L),
                found, caseRows(), DELIVERED, null).body();
        assertTrue(body.contains("\"evidence\":\"e1;shape=UNKNOWN;proof=PASSED:ssn-rules;for=OWN;"), body);
        assertTrue(body.contains("\"because\":\"its own Social Security Number label, a valid Social Security Number"
                + " (ssn-rules)\""), body);
        assertFalse(built().body().contains("\"evidence\""), "not recorded: no field");
    }

    @Test
    void task0317_theRecordNamesTheKindsListVersionThatSearchedTheCase() {
        String body = RedactionRecordService.build(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED,
                new RedactionRecordService.Delivered(DOC, 3, new Checksum("SHA-256", "ab".repeat(32)), 1234L),
                findings(), caseRows(), DELIVERED, "2026.12.1").body();
        assertTrue(body.contains("\"deliveredAt\":\"" + DELIVERED + "\",\"kindsListVersion\":\"2026.12.1\""), body);
        assertFalse(built().body().contains("kindsListVersion"), "a case searched before 0317 has no key");
    }

    @Test
    void task0322_theRecordNamesTheKindsAndPresetsOnByKeyAndNeverMakesThemUp() {
        String body = RedactionRecordService.build(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED,
                new RedactionRecordService.Delivered(DOC, 3, new Checksum("SHA-256", "ab".repeat(32)), 1234L),
                findings(), caseRows(), DELIVERED, "2026.12.1",
                new RedactionRecordService.Settings(Set.of("SSN", "MEDICAL_RECORD_NUMBER", "ITIN"), Set.of("GLBA"))).body();
        assertTrue(body.contains("\"kindsListVersion\":\"2026.12.1\",\"settings\":{\"kindsOn\":"
                + "[\"ITIN\",\"MEDICAL_RECORD_NUMBER\",\"SSN\"],\"presetsOn\":[\"GLBA\"]}"), body);
        assertFalse(built().body().contains("\"settings\""), "no settings known: no key");

        // At delivery: the settings in force then; a read that fails leaves the key out and still writes the record.
        Fixture fx = new Fixture();
        List<Instant> asked = new ArrayList<>();
        fx.service.withSettingsAt((tenant, at) -> {
            asked.add(at);
            return new RedactionRecordService.Settings(Set.of("SSN"), Set.of());
        });
        RedactionRecordService.Delivered d = new RedactionRecordService.Delivered(DOC, 3,
                new Checksum("SHA-256", "cd".repeat(32)), 10L);
        assertEquals(1, fx.service.writeAtDelivery(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED, List.of(d)));
        assertEquals(List.of(DELIVERED), asked);
        assertTrue(fx.stored.get(0).body().contains("\"settings\":{\"kindsOn\":[\"SSN\"],\"presetsOn\":[]}"),
                fx.stored.get(0).body());
        fx.service.withSettingsAt((tenant, at) -> { throw new IllegalStateException("audit down"); });
        assertEquals(1, fx.service.writeAtDelivery(TENANT, CASE, 2, "LOCAL_FOLDER", DELIVERED, List.of(d)));
        assertFalse(fx.stored.get(1).body().contains("\"settings\""), fx.stored.get(1).body());
    }

    @Test
    void task0362TheDeclaredDocumentTypeIsRecordedOnlyWhenSafe() {
        RedactionRecordService.Delivered d = new RedactionRecordService.Delivered(DOC, 3,
                new Checksum("SHA-256", "cd".repeat(32)), 10L);
        Fixture fx = new Fixture();
        fx.service.writeAtDelivery(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED, List.of(d));
        assertFalse(fx.stored.get(0).body().contains("documentType"), "unset: no key, as before");

        java.util.Map<Integer, String> declared = new java.util.HashMap<>();
        int[] cycle = {2};
        fx.service.withDocumentTypes((t, p) -> java.util.Optional.ofNullable(declared.get(cycle[0])));
        declared.put(2, "  Loan File 1003 ");
        declared.put(3, "Mary Smith <ssn 123-45-6789>");
        declared.put(4, "x".repeat(41));
        // cycle 5: none declared
        for (; cycle[0] <= 5; cycle[0]++) {
            assertEquals(1, fx.service.writeAtDelivery(TENANT, CASE, cycle[0], "LOCAL_FOLDER", DELIVERED, List.of(d)));
        }
        assertTrue(fx.stored.get(1).body().contains("\"documentType\":\"Loan File 1003\""), fx.stored.get(1).body());
        String unsafe = fx.stored.get(2).body();
        assertTrue(unsafe.contains("\"documentType\":\"UNSAFE\""), unsafe);
        assertFalse(unsafe.contains("Mary") || unsafe.contains("123-45"), "free text never reaches the record");
        assertTrue(fx.stored.get(3).body().contains("\"documentType\":\"UNSAFE\""), "over 40 characters");
        assertFalse(fx.stored.get(4).body().contains("documentType"), "none declared: no key");
    }

    @Test
    void task0362AFailedTypeReadStillWritesTheRecordMarkedUnread() {
        Fixture fx = new Fixture();
        fx.service.withDocumentTypes((t, p) -> { throw new IllegalStateException("db"); });
        assertEquals(1, fx.service.writeAtDelivery(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED, List.of(
                new RedactionRecordService.Delivered(DOC, 3, new Checksum("SHA-256", "cd".repeat(32)), 10L))));
        assertTrue(fx.stored.get(0).body().contains("\"documentType\":\"UNREAD\""), fx.stored.get(0).body());
    }

    @Test
    void theRecordHoldsNoValueFileNameOrNameFromTheDocument() {
        String body = built().body();
        for (String planted : PLANTED) assertFalse(body.contains(planted), planted);
        assertFalse(body.contains("\"value\":") || body.contains("\"ssn\":") || body.contains("\"borrower\":"),
                "keys outside the allow-list never reach the record");
    }

    @Test
    void anAutomaticItemNamesItsRuleAndAPersonsItemNamesThePersonTheTimeAndWhyItWasHeld() {
        String body = built().body();
        assertTrue(body.contains("\"decidedBy\":\"AUTOMATIC\",\"rule\":\"CONFIDENCE_POLICY\""), body);
        assertTrue(body.contains("\"decidedBy\":\"PERSON\",\"person\":\"Rita Reviewer\",\"personId\":\""
                + REVIEWER.value() + "\""), body);
        assertTrue(body.contains("\"heldReason\":\"LOW_CONFIDENCE\""), body);
    }

    @Test
    void aDismissedItemIsListedAsNotHiddenWithWhoAndWhy() {
        String body = built().body();
        assertTrue(body.contains("\"outcome\":\"NOT_HIDDEN\",\"shown\":null"), body);
        assertTrue(body.contains("\"heldReason\":\"POLICY_REVIEW\""), body);
    }

    @Test
    void anItemDecidedBeforeRecordsWereKeptSaysNotRecorded() {
        assertTrue(built().body().contains("\"kind\":\"PHONE_NUMBER\""));
        assertTrue(built().body().contains("\"decidedBy\":\"NOT_RECORDED\""));
    }

    @Test
    void theChecksAndFinishedPagesOfThisDocumentAreInItWithCountsOnly() {
        String body = built().body();
        assertTrue(body.contains("\"check\":\"DOCUMENT_REDACTION_VERIFIED\",\"result\":\"SUCCESS\""), body);
        assertTrue(body.contains("\"facts\":{\"pages\":\"3\",\"expectedRedactions\":\"2\",\"coveredRedactions\":\"2\","
                + "\"redactedPagesText\":\"OCR_LAYER\",\"valuesChecked\":\"2\"}"), body);
        assertTrue(body.contains("\"check\":\"DOCUMENT_FINAL_CHECK\""), body);
        assertFalse(body.contains("DOCUMENT_SECOND_CHECK"), "another document's check");
        assertTrue(body.contains("\"pagesFinished\":[{\"page\":2,\"person\":\"Rita Reviewer\""), body);
    }

    @Test
    void theRecordsOwnChecksumIsTheSha256OfItsBody() {
        RedactionRecord r = built();
        assertEquals(RedactionRecordService.sha256(r.body()), r.recordSha256());
        assertEquals(64, r.recordSha256().length());
        assertEquals("ab".repeat(32), r.fileChecksum());
    }

    @Test
    void aRetryAfterTheAcknowledgementWritesNoSecondRecordAndAFailureNeverUndoesTheDelivery() {
        Fixture fx = new Fixture();
        RedactionRecordService.Delivered d = new RedactionRecordService.Delivered(DOC, 3,
                new Checksum("SHA-256", "cd".repeat(32)), 10L);
        assertEquals(1, fx.service.writeAtDelivery(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED, List.of(d)));
        assertEquals(0, fx.service.writeAtDelivery(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED, List.of(d)));
        assertEquals(1, fx.stored.size());
        // A redelivered version gets its own record.
        assertEquals(1, fx.service.writeAtDelivery(TENANT, CASE, 2, "LOCAL_FOLDER", DELIVERED, List.of(d)));
        fx.failAdd = true;
        assertEquals(0, assertDoesNotThrow(() -> fx.service.writeAtDelivery(TENANT, CASE, 3, "LOCAL_FOLDER", DELIVERED, List.of(d))));
    }

    @Test
    void viewingARecordIsAuditedAndADocumentWithoutOneSaysNotRecorded() {
        Fixture fx = new Fixture();
        RedactionRecordService.Reader reader = new RedactionRecordService.Reader(TENANT, REVIEWER, CorrelationId.generate());
        RedactionRecordService.DocumentRecords none = fx.service.ofDocument(reader, DOC);
        assertTrue(none.records().isEmpty());
        assertTrue(none.documentKnown());
        assertEquals(AuditAction.REDACTION_RECORD_VIEWED, fx.audited.get(0).action());
        assertTrue(fx.audited.get(0).detail().contains("recorded=false"));

        fx.service.writeAtDelivery(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED, List.of(new RedactionRecordService.Delivered(
                DOC, 3, new Checksum("SHA-256", "ef".repeat(32)), 10L)));
        assertEquals(1, fx.service.ofDocument(reader, DOC).records().size());
        assertTrue(fx.audited.get(1).detail().contains("cycle=1, recordSha256="));
        assertArrayEquals(new byte[]{1, 2}, fx.service.pdf(reader, DOC, null));
        assertTrue(fx.audited.get(2).detail().startsWith("Redaction record pdf"));
    }

    @Test
    void anotherEntitysDocumentIsNotFoundAndNothingIsAudited() {
        Fixture fx = new Fixture();
        RedactionRecordService.Reader other = new RedactionRecordService.Reader(TenantId.generate(), REVIEWER,
                CorrelationId.generate());
        assertThrows(NotFoundException.class, () -> fx.service.ofDocument(other, DOC));
        assertThrows(NotFoundException.class, () -> fx.service.pdf(other, DOC, null));
        assertTrue(fx.audited.isEmpty());
    }

    /** Task 0307 (R12, owner Q4): a migration case's record says routing was skipped; a live case's record is unchanged. */
    @Test
    void aMigrationCasesRecordSaysRoutingSkippedAndALiveCasesRecordIsUnchanged() {
        com.securedoc.platform.domain.identity.IntegrationConnectionId place =
                com.securedoc.platform.domain.identity.IntegrationConnectionId.generate();
        Instant at = Instant.parse("2026-12-09T10:00:00Z");
        var live = com.securedoc.platform.domain.routing.RoutingRule.create(TENANT, "ATL",
                com.securedoc.platform.domain.routing.RoutingMarkerType.BARCODE, "TC-1",
                com.securedoc.platform.domain.routing.RoutingScanRegion.BOTH, place, true, at);
        var both = com.securedoc.platform.domain.routing.RoutingRule.create(TENANT, "ARCHIVE",
                com.securedoc.platform.domain.routing.RoutingMarkerType.BARCODE, "TC-2",
                com.securedoc.platform.domain.routing.RoutingScanRegion.BOTH, place, true,
                com.securedoc.platform.domain.routing.RuleScope.BOTH, at);
        com.securedoc.platform.application.port.out.RoutingRuleRepository rules =
                proxy(com.securedoc.platform.application.port.out.RoutingRuleRepository.class,
                        (name, args) -> name.equals("findEnabledByTenantId") ? List.of(live, both) : null);
        RedactionRecordService.Delivered d = new RedactionRecordService.Delivered(DOC, 3, new Checksum("SHA-256", "ab".repeat(32)), 10L);

        Fixture liveCase = new Fixture();
        liveCase.service.withRouting((t, p) -> com.securedoc.platform.domain.intake.IntakeType.LIVE, rules)
                .writeAtDelivery(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED, List.of(d));
        assertFalse(liveCase.stored.get(0).body().contains("routing"), "a live case's record has no routing field, as before");

        Fixture migration = new Fixture();
        migration.service.withRouting((t, p) -> com.securedoc.platform.domain.intake.IntakeType.MIGRATION, rules)
                .writeAtDelivery(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED, List.of(d));
        String body = migration.stored.get(0).body();
        assertTrue(body.contains("\"routing\":\"skipped: migration\""), body);
        assertTrue(body.contains("\"routingRulesLeftOut\":1"), "the Both rule still applies");
        assertFalse(body.contains("TC-1"), "no marker value");

        Fixture failing = new Fixture();
        assertEquals(0, failing.service.withRouting((t, p) -> { throw new IllegalStateException("db"); }, rules)
                .writeAtDelivery(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED, List.of(d)), "not recorded, never a record without the line");
    }

    @Test
    void task0351_theRecordCarriesTheEngineSettingsTheCaseStartedWith() {
        java.util.Map<com.securedoc.platform.application.settings.engine.EngineChoice, String> choices =
                new java.util.EnumMap<>(com.securedoc.platform.application.settings.engine.EngineChoice.class);
        choices.put(com.securedoc.platform.application.settings.engine.EngineChoice.TEXT_AI_MODEL, "text-a");
        choices.put(com.securedoc.platform.application.settings.engine.EngineChoice.CLERK, "on");
        var profile = new com.securedoc.platform.application.settings.engine.EngineProfile(
                UUID.fromString("00000000-0000-0000-0000-000000000351"), choices, DELIVERED, "install-settings");
        RedactionRecordService.Delivered d = new RedactionRecordService.Delivered(DOC, 3, new Checksum("SHA-256", "ab".repeat(32)), 10L);

        Fixture withProfile = new Fixture();
        withProfile.service.withEngineProfiles(proxy(com.securedoc.platform.application.port.out.EngineProfiles.class,
                        (name, args) -> name.equals("ofCase") ? Optional.of(profile) : null))
                .writeAtDelivery(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED, List.of(d));
        String body = withProfile.stored.get(0).body();
        assertTrue(body.contains("\"engine\":{\"profile\":\"00000000-0000-0000-0000-000000000351\",\"scan-reader\":\"doctr\","
                + "\"sideways-reader\":\"tesseract\",\"picture-ai-model\":\"\",\"text-ai-model\":\"text-a\","
                + "\"docling\":\"off\",\"clerk\":\"on\",\"manager-reread\":\"full-read\"}"), body);

        Fixture before0351 = new Fixture();
        before0351.service.withEngineProfiles(proxy(com.securedoc.platform.application.port.out.EngineProfiles.class,
                        (name, args) -> name.equals("ofCase") ? Optional.empty() : null))
                .writeAtDelivery(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED, List.of(d));
        assertFalse(before0351.stored.get(0).body().contains("\"engine\""), "a case from before 0351 has no key");

        Fixture failing = new Fixture();
        assertEquals(0, failing.service.withEngineProfiles(proxy(com.securedoc.platform.application.port.out.EngineProfiles.class,
                        (name, args) -> { throw new IllegalStateException("db"); }))
                .writeAtDelivery(TENANT, CASE, 1, "LOCAL_FOLDER", DELIVERED, List.of(d)), "not recorded, never a record without them");
        assertTrue(failing.stored.isEmpty());
    }

    /** In-memory record store, the document known only to TENANT, a PDF of two bytes. */
    private static final class Fixture {
        final List<RedactionRecord> stored = new ArrayList<>();
        final List<AuditRecord> audited = new ArrayList<>();
        boolean failAdd;
        final RedactionRecordService service;

        Fixture() {
            RedactionRecordRepository records = new RedactionRecordRepository() {
                @Override public void add(RedactionRecord r) {
                    if (failAdd) throw new IllegalStateException("database down");
                    stored.add(r);
                }
                @Override public boolean exists(UUID t, UUID d, int c) {
                    return stored.stream().anyMatch(r -> r.tenantId().equals(t) && r.documentId().equals(d) && r.exportCycle() == c);
                }
                @Override public List<RedactionRecord> ofDocument(UUID t, UUID d) {
                    return stored.stream().filter(r -> r.tenantId().equals(t) && r.documentId().equals(d))
                            .sorted((a, b) -> b.exportCycle() - a.exportCycle()).toList();
                }
                @Override public List<RedactionRecord> ofCase(UUID t, UUID p) {
                    return stored.stream().filter(r -> r.tenantId().equals(t) && r.packageId().equals(p)).toList();
                }
            };
            FindingRepository findingRepository = proxy(FindingRepository.class, (name, args) ->
                    name.equals("findByDocumentIdAndTenantId") ? findings() : null);
            DocumentRepository documents = proxy(DocumentRepository.class, (name, args) ->
                    name.equals("findByIdAndTenantId") && TENANT.equals(args[1])
                            ? Optional.of(new Object()) : Optional.empty());
            AuditQueryPort query = new AuditQueryPort() {
                @Override public List<AuditRecordSummary> findByFilter(AuditRecordFilter filter) { return List.of(); }
                @Override public List<AuditRecordSummary> caseRecords(TenantId t, String c, Set<String> a) { return caseRows(); }
            };
            AuditPort port = new AuditPort() { @Override public void record(AuditRecord r) { audited.add(r); } };
            service = new RedactionRecordService(records, findingRepository, query, documents, new AuditService(port),
                    record -> new byte[]{1, 2});
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, java.util.function.BiFunction<String, Object[], Object> answer) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, args) -> {
            if (m.getDeclaringClass() == Object.class) return m.invoke(new Object(), args);
            Object a = answer.apply(m.getName(), args);
            if (a == null && !m.getReturnType().equals(void.class)) {
                throw new UnsupportedOperationException(m.getName());
            }
            return a;
        });
    }
}
