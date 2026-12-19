package com.securedoc.platform.application.casefields.check;

import com.documentplatform.fields.FieldSpec;
import com.documentplatform.fields.FieldType;
import com.securedoc.platform.application.casefields.CaseFieldService;
import com.securedoc.platform.application.casefields.CaseFieldSettings;
import com.securedoc.platform.application.casefields.TestCaseFields;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.extraction.service.TextExtractionService;
import com.securedoc.platform.application.intake.batch.CaseBatchIntake;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.CaseBatchStore;
import com.securedoc.platform.application.port.out.CaseFieldCheckStore;
import com.securedoc.platform.application.port.out.CaseFieldCheckStore.State;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.ErasurePort;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.PackageLifecycleRepository;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.PdfFileIdentityPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStatus;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.application.port.out.PageRouteRepository;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.DocumentResult;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Result;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Source;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Kind;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Outcome;
import com.securedoc.platform.domain.vision.PageRoute;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.document.Page;
import com.securedoc.platform.domain.document.PackageMetadata;
import com.securedoc.platform.domain.document.PackageStatus;
import com.securedoc.platform.domain.document.PackageType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.ArtifactId;
import com.securedoc.platform.domain.identity.BusinessRecordId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.FindingId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Task 0107: the case-field check before export, with platform-fields in memory. The task's "Prove it" cases: an exact
 * match in one of six documents passes; a swapped-digit look-alike holds the case and blocks export; a value found
 * nowhere holds it; a document without the number beside ones that have it passes; a correction that names another
 * open case shows that case first.
 */
class CaseFieldCheckServiceTest {

    private final TenantId tenant = TenantId.generate();
    private final ActorId actor = ActorId.generate();
    private final AuthenticatedPrincipal principal = AuthenticatedPrincipal.of(actor, tenant, "reviewer", Set.of());
    private final TestCaseFields kit = new TestCaseFields();
    private final CaseFieldService fields;
    private final CaseFieldSettings settings;

    private final Map<PackageId, DocumentPackage> packages = new HashMap<>();
    private final Map<DocumentId, String> texts = new HashMap<>();
    private final Map<String, Store.Row> checks = new LinkedHashMap<>();
    private final Map<String, List<DocumentResult>> documentRows = new LinkedHashMap<>();
    /** Task 0156: the pages read from their own text (typed); every other page counts as OCR. */
    private final Set<String> typedPages = new LinkedHashSet<>();
    private final List<AuditRecord> audit = new ArrayList<>();
    private final List<PackageId> dispatched = new ArrayList<>();
    private Optional<PackageId> openCase = Optional.empty();
    /** Stored files of a document beyond its extracted text, by document. */
    private final Map<DocumentId, List<Artifact>> storedFiles = new HashMap<>();
    private int batch = 0;

    CaseFieldCheckServiceTest() {
        kit.add(tenant, FieldSpec.builder("contract_number", "Contract number", FieldType.TEXT).required(true).primary(true)
                .displayable(true).displayOrder(1));
        kit.add(tenant, FieldSpec.builder("member_number", "Member number", FieldType.TEXT).required(true).displayOrder(2));
        kit.add(tenant, FieldSpec.builder("first_name", "First name", FieldType.TEXT).displayOrder(3));
        kit.add(tenant, FieldSpec.builder("service_entity", "Service entity", FieldType.DROPDOWN).required(true)
                .options("001", "002").displayOrder(4));
        fields = kit.service();
        settings = kit.settings();
    }

    // ---- the gate ----------------------------------------------------------------------------------------------------

    @Test
    void anExactMatchInOneOfSixDocumentsLetsTheCaseGoOn() {
        DocumentPackage pkg = caseWith(record("779001127009", "79001127009", "Marisol"),
                "Exhibit photo 1", "Exhibit photo 2", "Exhibit photo 3", "Exhibit photo 4", "Exhibit photo 5",
                "Contract number: 779001127009\nMember number: 79001127009\nBorrower: Marisol Vandermeer");
        assertTrue(service().mayGoOn(pkg, CorrelationId.generate()));
        assertEquals(State.CLEAR, checks.get(key(pkg, 0)).state);
        assertEquals(Outcome.NOT_CHECKED, checks.get(key(pkg, 0)).outcomes.get("service_entity"), "a list code is not printed");
        assertEquals(AuditAction.CASE_FIELD_CHECK_CLEAR, audit.getLast().action());
    }

    @Test
    void aSwappedDigitHoldsTheCaseAndBlocksExportUntilAPersonDecides() {
        DocumentPackage pkg = caseWith(record("779001127009", "79001127009", "Marisol"),
                "Contract number: 779001127090\nMember number: 79001127009\nBorrower: Marisol", "Cover letter");
        CaseFieldCheckService service = service();
        assertFalse(service.mayGoOn(pkg, CorrelationId.generate()));
        Store.Row row = checks.get(key(pkg, 0));
        assertEquals(State.HELD, row.state);
        assertEquals(Outcome.DIFFERENT, row.outcomes.get("contract_number"), "task 0156: another value in the own place");
        assertEquals(Outcome.MATCHES, row.outcomes.get("member_number"));
        assertEquals(AuditAction.CASE_FIELD_CHECK_HELD, audit.getLast().action());
        assertFalse(audit.getLast().detail().contains("779001127"), "the audit line names no value");

        texts.replaceAll((id, t) -> "Contract number: 779001127009"); // read again? no: the stored check stands
        assertFalse(service.mayGoOn(pkg, CorrelationId.generate()), "export stays blocked until a person decides");
    }

    @Test
    void aValueNoDocumentPrintsIsNotAMismatch() {
        // Task 0156 (owner 30 Nov): "Not printed: the document doesn't carry the identifier. Never a mismatch." Before
        // 0156 this case was held (NOT_FOUND); v6-25 and v6-28 were held that way.
        DocumentPackage pkg = caseWith(record("779001127009", "79001127009", null), "A letter without numbers");
        assertTrue(service().mayGoOn(pkg, CorrelationId.generate()));
        assertEquals(Outcome.NOT_PRINTED, checks.get(key(pkg, 0)).outcomes.get("contract_number"));
        assertEquals(State.CLEAR, checks.get(key(pkg, 0)).state);
    }

    @Test
    void aCaseWhoseDocumentsCanNotBeReadIsHeld() {
        DocumentPackage pkg = caseWith(record("779001127009", "79001127009", null), "");
        assertFalse(service().mayGoOn(pkg, CorrelationId.generate()), "nothing was compared: a person looks (fail closed)");
        assertEquals(Outcome.NOT_READ, checks.get(key(pkg, 0)).outcomes.get("contract_number"));
    }

    @Test
    void aDocumentWithoutTheNumberBesideOnesWithItIsFine() {
        DocumentPackage pkg = caseWith(record("779001127009", "79001127009", null),
                "Contract 779001127009 member 79001127009", "Photograph only", "Re: 779001127009");
        assertTrue(service().mayGoOn(pkg, CorrelationId.generate()));
    }

    @Test
    void aFieldTheAdminMarkedNotPrintedIsNotChecked() {
        settings.markNotPrinted(tenant, Map.of("Member number", true));
        DocumentPackage pkg = caseWith(record("779001127009", "79001127009", null), "Contract 779001127009");
        assertTrue(service().mayGoOn(pkg, CorrelationId.generate()));
        assertEquals(Outcome.NOT_CHECKED, checks.get(key(pkg, 0)).outcomes.get("member_number"));
    }

    @Test
    void aCaseWithoutCaseFieldsIsNotChecked() {
        DocumentPackage pkg = caseWith(null, "Anything");
        assertTrue(service().mayGoOn(pkg, CorrelationId.generate()));
        assertTrue(checks.isEmpty());
    }

    @Test
    void aNewBatchIsCheckedAgain() {
        DocumentPackage pkg = caseWith(record("779001127009", "79001127009", null),
                "Contract number: 779001127009 / Member number: 79001127009");
        CaseFieldCheckService service = service();
        assertTrue(service.mayGoOn(pkg, CorrelationId.generate()));
        batch = 2;
        texts.replaceAll((id, t) -> "Contract number: 779001127090 / Member number: 79001127009");
        assertFalse(service.mayGoOn(pkg, CorrelationId.generate()));
        assertEquals(State.CLEAR, checks.get(key(pkg, 0)).state);
        assertEquals(State.HELD, checks.get(key(pkg, 2)).state);
    }

    // ---- the screen --------------------------------------------------------------------------------------------------

    @Test
    void theScreenShowsWhatWasEnteredAndTheLookAlikeFoundWithItsPage() {
        DocumentPackage pkg = caseWith(record("779001127009", "79001127009", "Marisol"),
                "Cover", "Loan application\fContract number: 779001127090\nMember 79001127009 Marisol");
        CaseFieldCheckService service = service();
        service.mayGoOn(pkg, CorrelationId.generate());
        var view = service.view(tenant, pkg.id(), pkg.businessRecordId().orElseThrow(), true).orElseThrow();
        assertEquals("HELD", view.state());
        var contract = view.fields().stream().filter(f -> f.key().equals("contract_number")).findFirst().orElseThrow();
        assertEquals("DIFFERENT", contract.outcome());
        assertEquals("779001127009", contract.entered());
        assertEquals("779001127090", contract.found());
        assertEquals(2, contract.places().getFirst().page());
        var entity = view.fields().stream().filter(f -> f.key().equals("service_entity")).findFirst().orElseThrow();
        assertTrue(entity.notPrinted());
        assertFalse(entity.correctable());
    }

    // ---- decisions ---------------------------------------------------------------------------------------------------

    @Test
    void keepAsEnteredNeedsAReasonThenTheCaseGoesOn() {
        DocumentPackage pkg = heldCase();
        CaseFieldCheckDecisions decisions = decisions();
        assertThrows(ValidationException.class, () -> decisions.decide(principal, pkg.id(),
                CaseFieldCheckDecisions.Choice.KEEP, Map.of(), "  ", false, CorrelationId.generate()));
        assertEquals(State.HELD, checks.get(key(pkg, 0)).state, "nothing changed without a reason");

        var outcome = decisions.decide(principal, pkg.id(), CaseFieldCheckDecisions.Choice.KEEP, Map.of(),
                "Checked with the member: the contract number is right", false, CorrelationId.generate());
        assertEquals(CaseFieldCheckDecisions.Kind.DECIDED, outcome.kind());
        assertTrue(outcome.resumed());
        assertEquals(State.KEPT, checks.get(key(pkg, 0)).state);
        assertEquals(List.of(pkg.id()), dispatched);
        assertEquals(PackageStatus.PROCESSING, pkg.status());
        assertTrue(service().mayGoOn(pkg, CorrelationId.generate()), "the gate now lets it go on");
        assertTrue(audit.stream().anyMatch(a -> a.action() == AuditAction.CASE_FIELD_CHECK_DECIDED
                && a.detail().contains("choice=KEEP") && a.detail().contains("reason=Checked with the member")));
    }

    @Test
    void saveWritesTheCorrectedValueToTheCaseRecord() {
        DocumentPackage pkg = heldCase();
        var outcome = decisions().decide(principal, pkg.id(), CaseFieldCheckDecisions.Choice.SAVE,
                Map.of("member_number", "79001127008"), "Typo at the scanner", false, CorrelationId.generate());
        assertEquals(CaseFieldCheckDecisions.Kind.DECIDED, outcome.kind());
        assertEquals(State.CORRECTED, checks.get(key(pkg, 0)).state);
        assertEquals("79001127008", fields.supplied(pkg.businessRecordId().orElseThrow(), tenant).get("member_number"));
    }

    @Test
    void saveWithNothingChangedIsRefused() {
        DocumentPackage pkg = heldCase();
        assertThrows(ValidationException.class, () -> decisions().decide(principal, pkg.id(),
                CaseFieldCheckDecisions.Choice.SAVE, Map.of("member_number", "79001127009"), "no change", false,
                CorrelationId.generate()));
        assertEquals(State.HELD, checks.get(key(pkg, 0)).state);
    }

    @Test
    void aCorrectionThatNamesAnotherOpenCaseShowsThatCaseFirstAndChangesNothing() {
        BusinessRecordId otherRecord = record("779001127090", "79001127009", null);
        PackageId other = PackageId.generate();
        DocumentPackage pkg = heldCase();
        openCase = Optional.of(other); // the corrected contract's open case (task 0104 matching)
        BusinessRecordId before = pkg.businessRecordId().orElseThrow();
        var outcome = decisions().decide(principal, pkg.id(), CaseFieldCheckDecisions.Choice.SAVE,
                Map.of("contract_number", "779001127090"), "The documents are right", false, CorrelationId.generate());
        assertEquals(CaseFieldCheckDecisions.Kind.MOVE_NEEDED, outcome.kind());
        assertEquals(other, outcome.otherCase());
        assertEquals(State.HELD, checks.get(key(pkg, 0)).state, "nothing is decided before the person confirms");
        assertEquals(before, pkg.businessRecordId().orElseThrow());
        assertNotEquals(otherRecord, before);
        assertTrue(dispatched.isEmpty());
    }

    /** Task 0268 part 5: the Primary field as the field check shows it, with one printed value. */
    private static CaseFieldCheckService.FieldView primaryShown(String printed, boolean offered, boolean hidden, String outcome) {
        return new CaseFieldCheckService.FieldView("contract_number", "Contract number", "TEXT", true, true, false, hidden,
                false, true, outcome, "779001127009", printed, 1, 1, List.of(), List.of(),
                List.of(new CaseFieldCheckService.ValueView(printed, printed, false, 1, offered ? 1 : 0, offered ? 0 : 1,
                        offered, "doc-1", 1, null)));
    }

    @Test
    void part5ThePrintedPrimaryValueOfAnotherOpenCaseIsNamedBeforeTheDecisionAndNothingChanges() {
        record("779001127090", "79001127009", null);
        PackageId other = PackageId.generate();
        DocumentPackage pkg = heldCase();
        openCase = Optional.of(other);
        BusinessRecordId before = pkg.businessRecordId().orElseThrow();
        assertEquals(Optional.of(other), decisions().otherCaseFor(tenant, pkg.id(), before,
                List.of(primaryShown("779001127090", true, false, "DIFFERENT"))));
        assertEquals(State.HELD, checks.get(key(pkg, 0)).state, "a warning only: nothing decided");
        assertEquals(before, pkg.businessRecordId().orElseThrow());
        assertEquals("779001127009", fields.supplied(before, tenant).get("contract_number"));
        assertTrue(dispatched.isEmpty());
    }

    @Test
    void part5AValueOfNoRecordNamesNoCaseAndCreatesNoRecord() {
        DocumentPackage pkg = heldCase();
        openCase = Optional.of(PackageId.generate()); // would answer for any record: the lookup must not reach it
        BusinessRecordId record = pkg.businessRecordId().orElseThrow();
        assertEquals(Optional.empty(), decisions().otherCaseFor(tenant, pkg.id(), record,
                List.of(primaryShown("779001127091", true, false, "DIFFERENT"))));
        assertEquals(Optional.empty(), fields.findByPrimary(tenant, Map.of("contract_number", "779001127091",
                "member_number", "79001127009")), "read only: no record was made for the printed value");
    }

    @Test
    void part5NoWarningWithoutAUsablePrintedValueForAHiddenOrMatchingPrimaryOrForThisSameCase() {
        record("779001127090", "79001127009", null);
        DocumentPackage pkg = heldCase();
        BusinessRecordId record = pkg.businessRecordId().orElseThrow();
        openCase = Optional.of(PackageId.generate());
        var lookup = decisions();
        assertEquals(Optional.empty(), lookup.otherCaseFor(tenant, pkg.id(), record,
                List.of(primaryShown("779001127090", false, false, "DIFFERENT"))), "read from a scan only: never offered");
        assertEquals(Optional.empty(), lookup.otherCaseFor(tenant, pkg.id(), record,
                List.of(primaryShown("779001127090", true, true, "DIFFERENT"))), "hidden from this person");
        assertEquals(Optional.empty(), lookup.otherCaseFor(tenant, pkg.id(), record,
                List.of(primaryShown("779001127090", true, false, "MATCHES"))), "nothing to decide");
        assertEquals(Optional.empty(), lookup.otherCaseFor(tenant, pkg.id(), record, List.of()), "no Primary field shown");
        openCase = Optional.of(pkg.id());
        assertEquals(Optional.empty(), lookup.otherCaseFor(tenant, pkg.id(), record,
                List.of(primaryShown("779001127090", true, false, "DIFFERENT"))), "this case is not another case");
    }

    @Test
    void aCorrectedContractWithoutAnotherCaseMovesThisCaseToItsRecord() {
        DocumentPackage pkg = heldCase();
        BusinessRecordId before = pkg.businessRecordId().orElseThrow();
        var outcome = decisions().decide(principal, pkg.id(), CaseFieldCheckDecisions.Choice.SAVE,
                Map.of("contract_number", "779001127090"), "The documents are right", false, CorrelationId.generate());
        assertEquals(CaseFieldCheckDecisions.Kind.DECIDED, outcome.kind());
        assertNotEquals(before, pkg.businessRecordId().orElseThrow());
        assertEquals("779001127090", fields.supplied(pkg.businessRecordId().orElseThrow(), tenant).get("contract_number"));
    }

    @Test
    void aCheckThatIsNotHeldCannotBeDecided() {
        DocumentPackage pkg = caseWith(record("779001127009", "79001127009", null), "Contract 779001127009 79001127009");
        service().mayGoOn(pkg, CorrelationId.generate());
        assertThrows(ValidationException.class, () -> decisions().decide(principal, pkg.id(),
                CaseFieldCheckDecisions.Choice.KEEP, Map.of(), "why", false, CorrelationId.generate()));
    }

    // ---- task 0156 ---------------------------------------------------------------------------------------------------

    @Test
    void d19aTypedNoteThatMatchesLetsAScanOneDigitOffPassAndEachDocumentsResultIsStored() {
        // The owner's D19 example: entered 610050223890 = the typed promissory note; the scanned purchase agreement OCR
        // read 610050223800. Before 0156 this held the case (LOOKS_ALIKE).
        DocumentPackage pkg = caseWith(record("610050223890", "14893822130", null),
                "PROMISSORY NOTE\nContract Number: 610050223890\nMember Number: 14893822130",
                "PURCHASE AGREEMENT\nContract No. 610050223800");
        typed(pkg, 1, 1);
        assertTrue(service().mayGoOn(pkg, CorrelationId.generate()));
        assertEquals(Outcome.MATCHES, checks.get(key(pkg, 0)).outcomes.get("contract_number"));
        List<DocumentResult> stored = documentRows.get(key(pkg, 0));
        DocumentResult note = stored.stream().filter(r -> r.fieldKey().equals("contract_number")
                && r.documentId().equals(pkg.documents().get(0).id().value())).findFirst().orElseThrow();
        DocumentResult scan = stored.stream().filter(r -> r.fieldKey().equals("contract_number")
                && r.documentId().equals(pkg.documents().get(1).id().value())).findFirst().orElseThrow();
        assertEquals(Result.MATCHES, note.result());
        assertEquals(Source.TYPED, note.source());
        assertEquals(Result.CLOSE, scan.result());
        assertEquals(Source.OCR, scan.source());
        assertFalse(audit.getLast().detail().contains("6100502238"), "the audit line names no value");
    }

    @Test
    void aDocumentOfAnotherContractHoldsTheCaseEvenWhenTheOthersMatch() {
        // v6-02: one document belongs to another contract. Before 0156 one matching document was enough (CLEAR).
        DocumentPackage pkg = caseWith(record("610050223890", "14893822130", null),
                "Contract Number: 610050223890\nMember Number: 14893822130",
                "Contract Number: 610077441200\nMember Number: 14893822130");
        typed(pkg, 1, 1);
        typed(pkg, 2, 1);
        assertFalse(service().mayGoOn(pkg, CorrelationId.generate()));
        assertEquals(Outcome.DIFFERENT, checks.get(key(pkg, 0)).outcomes.get("contract_number"));
        assertEquals(List.of("DIFFERENT"), service().heldReasons(tenant, pkg.id()));
    }

    @Test
    void theScreenListsEachDocumentAndOffersOnlyATypedValueCleanedToTheFieldsFormat() {
        DocumentPackage pkg = caseWith(record("610050223890", "14893822130", null),
                "Contract Number: 6100-5022-3891\nMember Number: 14893822130",
                "Contract Number: 610050223890",
                "Member Number: 148936221 30\nContract Number: 6100 5022 3777");
        typed(pkg, 1, 1);
        typed(pkg, 2, 1);
        CaseFieldCheckService service = service();
        assertFalse(service.mayGoOn(pkg, CorrelationId.generate()));
        var view = service.view(tenant, pkg.id(), pkg.businessRecordId().orElseThrow(), true).orElseThrow();
        var contract = view.fields().stream().filter(f -> f.key().equals("contract_number")).findFirst().orElseThrow();
        assertEquals(List.of("DIFFERENT", "MATCHES", "DIFFERENT"),
                contract.results().stream().map(CaseFieldCheckService.DocumentResultView::result).toList());
        assertEquals("TYPED", contract.results().get(0).source());
        assertEquals("OCR", contract.results().get(2).source());
        var entered = contract.values().get(0);
        assertTrue(entered.entered());
        assertEquals(1, entered.documents());
        assertEquals(1, entered.typed());
        var typedValue = contract.values().stream().filter(v -> "610050223891".equals(v.cleaned())).findFirst().orElseThrow();
        assertTrue(typedValue.offered(), "a typed document's value, cleaned to digits, is offered");
        assertEquals("6100-5022-3891", typedValue.value());
        assertEquals(pkg.documents().get(0).id().value().toString(), typedValue.firstDocumentId());
        assertEquals(1, typedValue.firstPage());
        var scannedValue = contract.values().stream().filter(v -> "610050223777".equals(v.cleaned())).findFirst().orElseThrow();
        assertFalse(scannedValue.offered(), "a value read only from a scan is never offered");
        assertEquals(1, scannedValue.scanned());
        var member = view.fields().stream().filter(f -> f.key().equals("member_number")).findFirst().orElseThrow();
        assertEquals("MATCHES", member.outcome(), "the member number on the scan is Close, and Close on it passes");
    }

    @Test
    void cleaningANumberDropsSeparatorsOnlyAndAnIdKeepsItsLetters() {
        assertEquals("610050223890", CaseFieldCheckService.cleaned(Kind.DIGITS, " 6100-5022-3890 "));
        assertEquals("14893622130", CaseFieldCheckService.cleaned(Kind.DIGITS, "148936221 30"));
        assertEquals("61005O223800", CaseFieldCheckService.cleaned(Kind.DIGITS, "6100 5O22 3800"),
                "a letter in a number stays, so the field's rules refuse it");
        assertEquals("AB12345X", CaseFieldCheckService.cleaned(Kind.IDENTIFIER, "AB-12345/X"));
    }

    @Test
    void aCleanedValueThatFailsTheFieldsRulesIsNotOffered() {
        FieldSpec eightDigits = FieldSpec.builder("loan_number", "Loan number", FieldType.NUMBER).maxLength(8).build();
        List<DocumentResult> results = List.of(new DocumentResult(UUID.randomUUID(), "loan_number", Result.DIFFERENT,
                Source.TYPED, 1, "12345-6789"));
        var values = CaseFieldCheckService.values(eightDigits, Kind.DIGITS, List.of("12345678"), results, true);
        assertEquals(2, values.size());
        assertNull(values.get(1).cleaned(), "123456789 has 9 digits: it fails the field's rules");
        assertFalse(values.get(1).offered());
    }

    // ---- task 0269a: either reader matching the case value is a match (owner 6 Dec 22:30) -----------------------------

    /** The owner's case: a scan read "58088961 E070" for 580889611070, no member number printed: Close, unconfirmed. */
    private static final String MISREAD = "Contract number: 58088961 E070";

    @Test
    void task0269a_eitherReaderWithTheExactCaseValueIsAMatch() {
        DocumentPackage pkg = caseWith(record("580889611070", "79001127009", null), MISREAD);
        Map<String, String> python = new HashMap<>(Map.of(pkg.documents().getFirst().id() + "/1",
                "Contract number: 580889611070"));
        Map<String, String> standard = new HashMap<>(Map.of(pkg.documents().getFirst().id() + "/1", MISREAD));
        assertTrue(service().withEitherReader(readings(python, standard)).mayGoOn(pkg, CorrelationId.generate()),
                "the Python reading has the exact case value: no field check");
        assertEquals(Outcome.MATCHES, checks.get(key(pkg, 0)).outcomes.get("contract_number"));
    }

    @Test
    void task0269a_switchedOffOrNoReaderExact_heldAsBefore_withBothReadsShown() {
        DocumentPackage off = caseWith(record("580889611070", "79001127009", null), MISREAD);
        assertFalse(service().mayGoOn(off, CorrelationId.generate()), "switch off: held as before (red before 0269a)");
        assertEquals(Outcome.CLOSE_UNCONFIRMED, checks.get(key(off, 0)).outcomes.get("contract_number"));

        DocumentPackage pkg = caseWith(record("580889611070", "79001127009", null), MISREAD);
        String page = pkg.documents().getFirst().id() + "/1";
        CaseFieldCheckService service = service().withEitherReader(readings(
                new HashMap<>(Map.of(page, "Contract number: 58088961 E07O")),
                new HashMap<>(Map.of(page, "Contract number: 58088961 8070"))));
        assertFalse(service.mayGoOn(pkg, CorrelationId.generate()), "neither reader has the exact value: held");
        pkg.completeProcessing();
        var view = service.view(tenant, pkg.id(), pkg.businessRecordId().orElseThrow(), true).orElseThrow();
        var contract = view.fields().stream().filter(f -> f.key().equals("contract_number")).findFirst().orElseThrow();
        var result = contract.results().getFirst();
        assertEquals("CLOSE", result.result());
        assertEquals("58088961 E07O", result.read1(), "read 1: the Python reading");
        assertEquals("58088961 8070", result.read2(), "read 2: the standard reading");
    }

    @Test
    void task0269a_aTypedDifferenceIsNeverReadAgain_andAReadingNeverMakesItWorse() {
        DocumentPackage typed = caseWith(record("580889611070", "79001127009", null), "Contract number: 580889611079");
        typed(typed, 1, 1);
        List<String> asked = new ArrayList<>();
        CaseFieldPageReadings counting = new CaseFieldPageReadings(artifacts(), storage(), (in, mime) -> {
            throw new AssertionError("not read");
        }) {
            @Override
            public Optional<com.securedoc.platform.application.port.out.TextExtractionPort.PageText> read(
                    Document document, int page, com.securedoc.platform.application.reading.ReadingEngine engine) {
                asked.add(document.id() + "/" + page);
                return Optional.empty();
            }
        };
        assertFalse(service().withEitherReader(counting).mayGoOn(typed, CorrelationId.generate()));
        assertTrue(asked.isEmpty(), "a typed page is what it is: " + asked);

        DocumentPackage pkg = caseWith(record("580889611070", "79001127009", null), MISREAD);
        String page = pkg.documents().getFirst().id() + "/1";
        CaseFieldCheckService service = service().withEitherReader(readings(
                new HashMap<>(Map.of(page, "Contract number: 999999999999")), new HashMap<>()));
        assertFalse(service.mayGoOn(pkg, CorrelationId.generate()));
        assertEquals(Outcome.CLOSE_UNCONFIRMED, checks.get(key(pkg, 0)).outcomes.get("contract_number"),
                "another reading's other value never turns a Close into a Different");
    }

    /** Page readings from maps ("documentId/page" to text); a missing page was not read. */
    private CaseFieldPageReadings readings(Map<String, String> python, Map<String, String> standard) {
        return new CaseFieldPageReadings(artifacts(), storage(), (in, mime) -> {
            throw new AssertionError("not read");
        }) {
            @Override
            public Optional<com.securedoc.platform.application.port.out.TextExtractionPort.PageText> read(
                    Document document, int page, com.securedoc.platform.application.reading.ReadingEngine engine) {
                String text = (engine == com.securedoc.platform.application.reading.ReadingEngine.PYTHON ? python
                        : standard).get(document.id() + "/" + page);
                return text == null ? Optional.empty() : Optional.of(
                        new com.securedoc.platform.application.port.out.TextExtractionPort.PageText(page, 1000, 1400, text));
            }
        };
    }

    // ---- set-up ------------------------------------------------------------------------------------------------------

    // ---- task 0268: required at export -------------------------------------------------------------------------------

    /** A number field required at export only, eight digits, with no value on the case. */
    private void loanReferenceRequiredAtExport() {
        kit.add(tenant, FieldSpec.builder("loan_reference", "Loan reference", FieldType.NUMBER).exactLength(8)
                .displayOrder(5));
        settings.markRequiredAtExport(tenant, Map.of("Loan reference", true));
    }

    @Test
    void task0268_aFieldRequiredAtExportWithNoValueHoldsTheCaseAndItsPrintedValueIsOffered() {
        loanReferenceRequiredAtExport();
        DocumentPackage pkg = caseWith(record("779001127009", "79001127009", null),
                "Contract number: 779001127009\nLoan reference: 4402-7731");
        typed(pkg, 1, 1);
        CaseFieldCheckService service = service();
        assertFalse(service.mayGoOn(pkg, CorrelationId.generate()), "never exported without it");
        assertEquals(State.HELD, checks.get(key(pkg, 0)).state);
        assertEquals(Outcome.MISSING, checks.get(key(pkg, 0)).outcomes.get("loan_reference"));
        assertEquals(Outcome.MATCHES, checks.get(key(pkg, 0)).outcomes.get("contract_number"));
        assertFalse(audit.getLast().detail().contains("4402"), "the audit line names no value");

        var view = service.view(tenant, pkg.id(), pkg.businessRecordId().orElseThrow(), true).orElseThrow();
        var loan = view.fields().stream().filter(f -> f.key().equals("loan_reference")).findFirst().orElseThrow();
        assertEquals("MISSING", loan.outcome());
        assertEquals("", loan.entered());
        assertEquals(1, loan.values().size(), "no entered value is listed: only what the documents show");
        assertEquals("44027731", loan.values().getFirst().cleaned());
        assertTrue(loan.values().getFirst().offered(), "typed, passes the field's rules");
    }

    @Test
    void task0268_aMissingValueReadOnlyFromAScanIsShownButNotOffered() {
        loanReferenceRequiredAtExport();
        DocumentPackage pkg = caseWith(record("779001127009", "79001127009", null),
                "Contract number: 779001127009\nLoan reference: 4402-7731");
        CaseFieldCheckService service = service();
        assertFalse(service.mayGoOn(pkg, CorrelationId.generate()));
        var loan = service.view(tenant, pkg.id(), pkg.businessRecordId().orElseThrow(), true).orElseThrow().fields()
                .stream().filter(f -> f.key().equals("loan_reference")).findFirst().orElseThrow();
        assertFalse(loan.values().getFirst().offered(), "a value read only from a scan is never offered");
    }

    @Test
    void task0268_aNameRequiredAtExportIsNotLookedForAndThePersonEntersIt() {
        settings.markRequiredAtExport(tenant, Map.of("First name", true));
        DocumentPackage pkg = caseWith(record("779001127009", "79001127009", null),
                "Contract number: 779001127009\nFirst name: Marisol");
        typed(pkg, 1, 1);
        CaseFieldCheckService service = service();
        assertFalse(service.mayGoOn(pkg, CorrelationId.generate()));
        var first = service.view(tenant, pkg.id(), pkg.businessRecordId().orElseThrow(), true).orElseThrow().fields()
                .stream().filter(f -> f.key().equals("first_name")).findFirst().orElseThrow();
        assertEquals("MISSING", first.outcome());
        assertTrue(first.values().isEmpty(), "never part of a name taken from a page");
        pkg.completeProcessing();

        CaseFieldCheckDecisions decisions = decisions();
        var keep = assertThrows(ValidationException.class, () -> decisions.decide(principal, pkg.id(),
                CaseFieldCheckDecisions.Choice.KEEP, Map.of(), "Looks fine", false, CorrelationId.generate()));
        assertTrue(keep.getMessage().contains("First name is needed before export"), keep.getMessage());
        assertThrows(ValidationException.class, () -> decisions.decide(principal, pkg.id(),
                CaseFieldCheckDecisions.Choice.SAVE, Map.of("first_name", " "), "Entered", false, CorrelationId.generate()));
        assertEquals(State.HELD, checks.get(key(pkg, 0)).state, "nothing changed");

        var outcome = decisions.decide(principal, pkg.id(), CaseFieldCheckDecisions.Choice.SAVE,
                Map.of("first_name", "Marisol"), "Document shows the right value", false, CorrelationId.generate());
        assertEquals(CaseFieldCheckDecisions.Kind.DECIDED, outcome.kind());
        assertEquals(State.CORRECTED, checks.get(key(pkg, 0)).state);
        assertEquals("Marisol", fields.supplied(pkg.businessRecordId().orElseThrow(), tenant).get("first_name"));
        assertTrue(audit.stream().anyMatch(a -> a.action() == AuditAction.CASE_FIELD_CHECK_DECIDED
                && a.detail().contains("enteredByReviewer=first_name") && !a.detail().contains("Marisol")));
        assertTrue(service().mayGoOn(pkg, CorrelationId.generate()), "the value is there: the case goes on");
    }

    @Test
    void task0268_aCaseAlreadyClearIsHeldAgainAtItsNextExportWhenAFieldBecomesRequired() {
        DocumentPackage pkg = caseWith(record("779001127009", "79001127009", null), "Contract number: 779001127009");
        CaseFieldCheckService service = service();
        assertTrue(service.mayGoOn(pkg, CorrelationId.generate()));
        assertEquals(State.CLEAR, checks.get(key(pkg, 0)).state);

        settings.markRequiredAtExport(tenant, Map.of("First name", true));
        assertFalse(service.mayGoOn(pkg, CorrelationId.generate()), "checked at its next export (answer 3)");
        assertEquals(State.HELD, checks.get(key(pkg, 0)).state);
        assertEquals(Outcome.MISSING, checks.get(key(pkg, 0)).outcomes.get("first_name"));
        assertTrue(audit.getLast().detail().contains("held again"));
    }

    @Test
    void aMovedPasswordProtectedDocumentTakesTheFileAsReceivedWithIt() throws Exception {
        DocumentPackage pkg = heldCase();
        DocumentId document = pkg.documents().get(0).id();
        DocumentId originalKey = DocumentId.generate(), keptKey = DocumentId.generate();
        texts.put(originalKey, "the unlocked copy");
        texts.put(keptKey, "the file as sent, locked");
        storedFiles.put(document, List.of(stored(document, ArtifactType.ORIGINAL, originalKey),
                stored(document, ArtifactType.ORIGINAL_AS_RECEIVED, keptKey)));

        List<CaseBatchIntake.IncomingFile> files = decisions().filesToMove(tenant, pkg);

        assertEquals(1, files.size());
        assertNotNull(files.get(0).asReceived(), "the file as received goes with the moved document");
        try (InputStream in = files.get(0).content().openStream(); InputStream kept = files.get(0).asReceived().openStream()) {
            assertEquals("the unlocked copy", new String(in.readAllBytes(), StandardCharsets.UTF_8));
            assertEquals("the file as sent, locked", new String(kept.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void aMovedOrdinaryDocumentHasNoFileAsReceived() {
        DocumentPackage pkg = heldCase();
        DocumentId document = pkg.documents().get(0).id();
        DocumentId originalKey = DocumentId.generate();
        texts.put(originalKey, "the original");
        storedFiles.put(document, List.of(stored(document, ArtifactType.ORIGINAL, originalKey)));

        assertNull(decisions().filesToMove(tenant, pkg).get(0).asReceived());
    }

    /** A stored file of {@code document}; the test storage reads it from {@code texts} under {@code key}. */
    private Artifact stored(DocumentId document, ArtifactType type, DocumentId key) {
        return Artifact.reconstitute(ArtifactId.generate(), tenant, document, type, MimeType.of("application/pdf"), 10,
                Checksum.sha256("a".repeat(64)), Instant.now(), ArtifactStatus.AVAILABLE,
                ArtifactStorageReference.of("local", "test", key.value().toString()), Instant.now());
    }

    private DocumentPackage heldCase() {
        DocumentPackage pkg = caseWith(record("779001127009", "79001127009", null),
                "Contract number: 779001127090 member 79001127009");
        assertFalse(service().mayGoOn(pkg, CorrelationId.generate()));
        pkg.completeProcessing(); // PROCESSING -> PENDING_REVIEW, as the gate's caller does
        return pkg;
    }

    private BusinessRecordId record(String contract, String member, String firstName) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("contract_number", contract);
        values.put("member_number", member);
        values.put("service_entity", "001");
        if (firstName != null) values.put("first_name", firstName);
        return fields.resolveOrCreate(tenant, values).businessRecordId();
    }

    /** A case in processing whose documents are all processed; each text is one document, pages split by \f. */
    private DocumentPackage caseWith(BusinessRecordId record, String... documentTexts) {
        PackageId id = PackageId.generate();
        List<Document> docs = new ArrayList<>();
        int n = 0;
        for (String text : documentTexts) {
            String[] pages = text.split("\f", -1);
            Document d = Document.create(tenant, id, FileName.of("doc-" + (++n) + ".pdf"), MimeType.of("application/pdf"),
                    10, Checksum.sha256(UUID.randomUUID().toString().replace("-", "") + "00000000000000000000000000000000".substring(0, 32)),
                    DocumentType.PDF);
            d.startExtraction();
            List<Page> read = new ArrayList<>();
            for (int p = 0; p < pages.length; p++) read.add(Page.withText(p + 1, 612, 792, "x"));
            d.completeExtraction(read);
            d.startRedaction();
            d.completeProcessing();
            docs.add(d);
            texts.put(d.id(), String.join(TextExtractionService.PAGE_SEPARATOR, pages));
        }
        DocumentPackage pkg = DocumentPackage.reconstitute(id, tenant, PackageType.FOLDER_INTAKE, record, null, null,
                actor, Instant.now(), PackageStatus.PROCESSING, PackageMetadata.empty(), docs, Instant.now());
        packages.put(id, pkg);
        return pkg;
    }

    private String key(DocumentPackage pkg, int batchNumber) {
        return pkg.id() + "/" + batchNumber;
    }

    private CaseFieldCheckService service() {
        return new CaseFieldCheckService(fields, settings, documents(), new CaseDocumentTexts(artifacts(), storage()),
                batches(), new Store(), new AuditService(audit::add), Clock.systemUTC()).withPageRoutes(routes());
    }

    /** Task 0156: a typed page has a route without OCR; an OCR page has its confidence. */
    private PageRouteRepository routes() {
        return new PageRouteRepository() {
            @Override public void save(TenantId t, DocumentId d, List<PageRoute> r) { }
            @Override public List<PageRoute> findByDocument(TenantId t, DocumentId d) {
                String text = texts.get(d);
                int pages = text == null ? 0
                        : text.split(java.util.regex.Pattern.quote(TextExtractionService.PAGE_SEPARATOR), -1).length;
                List<PageRoute> out = new ArrayList<>();
                for (int p = 1; p <= pages; p++) {
                    out.add(new PageRoute(p, PageRoute.Path.FAST, Set.of(),
                            typedPages.contains(d + "/" + p) ? null : 0.9, List.of()));
                }
                return out;
            }
        };
    }

    private void typed(DocumentPackage pkg, int document, int page) {
        typedPages.add(pkg.documents().get(document - 1).id() + "/" + page);
    }

    private CaseFieldCheckDecisions decisions() {
        PackageLifecycleRepository lifecycles = new PackageLifecycleRepository() {
            @Override public Optional<com.securedoc.platform.domain.lifecycle.PackageLifecycle> findByPackageIdAndTenantId(PackageId p, TenantId t) { return Optional.empty(); }
            @Override public void save(com.securedoc.platform.domain.lifecycle.PackageLifecycle l) { }
            @Override public List<com.securedoc.platform.domain.lifecycle.PackageLifecycle> findDueRedactedPurge(Instant now, int limit) { return List.of(); }
            @Override public List<com.securedoc.platform.domain.lifecycle.PackageLifecycle> findDueFinalPurge(Instant now, int limit) { return List.of(); }
        };
        CaseBatchIntake intake = new CaseBatchIntake(batches(), packageRepository(), lifecycles,
                (command, p) -> { throw new AssertionError("nothing is uploaded here"); },
                (command, p) -> { throw new AssertionError("nothing is submitted here"); },
                in -> PdfFileIdentityPort.PdfIdentity.NONE, Clock.systemUTC());
        ErasurePort erasure = new ErasurePort() {
            @Override public void eraseArtifact(Artifact artifact, Reason reason) { }
            @Override public void eraseUnsavedFile(PackageId p, Artifact artifact, Reason reason) { }
            @Override public void eraseCaseFiles(TenantId t, PackageId p, Reason reason) { }
            @Override public int eraseUnusedCaseFields(int limit, Reason reason) { return 0; }
        };
        return new CaseFieldCheckDecisions(service(), new Store(), fields, batches(), intake, packageRepository(),
                findings(), artifacts(), storage(), erasure, command -> dispatched.add(command.packageId()),
                new AuditService(audit::add), Clock.systemUTC());
    }

    private PackageRepository packageRepository() {
        return new PackageRepository() {
            @Override public void save(DocumentPackage p) { packages.put(p.id(), p); }
            @Override public Optional<DocumentPackage> findByIdAndTenantId(PackageId id, TenantId t) { return Optional.ofNullable(packages.get(id)); }
            @Override public List<DocumentPackage> findByTenantId(TenantId t, int offset, int limit) { return List.of(); }
            @Override public Optional<DocumentPackage> findByTenantIdAndIntakeFingerprint(TenantId t, String f) { return Optional.empty(); }
            @Override public List<DocumentPackage> findByStatus(PackageStatus s, int limit) { return List.of(); }
        };
    }

    private DocumentRepository documents() {
        return new DocumentRepository() {
            @Override public void save(Document document) { }
            @Override public Optional<Document> findByIdAndTenantId(DocumentId id, TenantId t) {
                return packages.values().stream().flatMap(p -> p.documents().stream()).filter(d -> d.id().equals(id)).findFirst();
            }
            @Override public List<Document> findByPackageIdAndTenantId(PackageId id, TenantId t) {
                DocumentPackage p = packages.get(id);
                return p == null ? List.of() : p.documents();
            }
        };
    }

    private FindingRepository findings() {
        return new FindingRepository() {
            @Override public void save(Finding finding) { }
            @Override public void saveAll(List<Finding> list) { }
            @Override public Optional<Finding> findByIdAndTenantId(FindingId id, TenantId t) { return Optional.empty(); }
            @Override public List<Finding> findByDocumentIdAndTenantId(DocumentId id, TenantId t) { return List.of(); }
            @Override public void deleteByDocumentIdAndTenantId(DocumentId id, TenantId t) { }
        };
    }

    private ArtifactRepository artifacts() {
        return new ArtifactRepository() {
            @Override public void save(Artifact artifact) { }
            @Override public Optional<Artifact> findByIdAndTenantId(ArtifactId id, TenantId t) { return Optional.empty(); }
            @Override public List<Artifact> findByDocumentIdAndTenantId(DocumentId documentId, TenantId t) {
                if (storedFiles.containsKey(documentId)) return storedFiles.get(documentId);
                if (!texts.containsKey(documentId)) return List.of();
                return List.of(Artifact.reconstitute(ArtifactId.generate(), tenant, documentId, ArtifactType.EXTRACTED_TEXT,
                        MimeType.plainText(), 10, Checksum.sha256("a".repeat(64)), Instant.now(), ArtifactStatus.AVAILABLE,
                        ArtifactStorageReference.of("local", "test", documentId.value().toString()), Instant.now()));
            }
        };
    }

    private StoragePort storage() {
        return new StoragePort() {
            @Override public ArtifactStorageReference store(TenantId t, String path, InputStream content, long size, String mime) {
                throw new AssertionError("nothing is stored here");
            }
            @Override public InputStream retrieve(ArtifactStorageReference reference) {
                String text = texts.get(DocumentId.of(UUID.fromString(reference.key())));
                return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
            }
            @Override public void delete(ArtifactStorageReference reference) { }
        };
    }

    private CaseBatchStore batches() {
        return new CaseBatchStore() {
            @Override public List<com.securedoc.platform.domain.document.version.DocumentVersionRecognition.Known> knownVersions(TenantId t, PackageId p) { return List.of(); }
            @Override public Optional<PackageId> openCaseFor(TenantId t, UUID r) { return openCase; }
            @Override public Batch openBatch(TenantId t, PackageId p, String s, Instant at) { throw new AssertionError(); }
            @Override public Optional<BatchState> latestBatch(TenantId t, PackageId p) {
                return batch == 0 ? Optional.empty() : Optional.of(new BatchState(UUID.randomUUID(), batch, "RECEIVED"));
            }
            @Override public Set<String> recordedFiles(TenantId t, UUID b) { return Set.of(); }
            @Override public void markNothingNew(TenantId t, UUID b) { }
            @Override public void recordFile(TenantId t, PackageId p, UUID b, ReceivedFile f) { }
            @Override public void setVersion(TenantId t, UUID d, UUID b,
                                             com.securedoc.platform.domain.document.version.DocumentVersionRecognition.Result r,
                                             String pdf, String xmp, String src) { }
        };
    }

    /** case_field_checks in memory, shared by every service of the test. */
    private final class Store implements CaseFieldCheckStore {
        final class Row {
            State state;
            Map<String, Outcome> outcomes;
            final int batchNumber;

            Row(State state, Map<String, Outcome> outcomes, int batchNumber) {
                this.state = state;
                this.outcomes = outcomes;
                this.batchNumber = batchNumber;
            }
        }

        @Override public Optional<Stored> find(TenantId t, PackageId p, int b) {
            Row r = checks.get(p + "/" + b);
            return r == null ? Optional.empty() : Optional.of(new Stored(b, r.state, r.outcomes, Instant.now()));
        }

        @Override public Optional<Stored> latest(TenantId t, PackageId p) {
            return checks.entrySet().stream().filter(e -> e.getKey().startsWith(p + "/"))
                    .map(e -> new Stored(e.getValue().batchNumber, e.getValue().state, e.getValue().outcomes, Instant.now()))
                    .reduce((a, b) -> b.batchNumber() > a.batchNumber() ? b : a);
        }

        @Override public void record(TenantId t, PackageId p, int b, State state, Map<String, Outcome> outcomes, Instant at) {
            checks.putIfAbsent(p + "/" + b, new Row(state, new LinkedHashMap<>(outcomes), b));
        }

        @Override public boolean decide(TenantId t, PackageId p, int b, State decided, ActorId a, Instant at) {
            Row r = checks.get(p + "/" + b);
            if (r == null || r.state != State.HELD) return false;
            r.state = decided;
            return true;
        }

        @Override public boolean holdAgain(TenantId t, PackageId p, int b, Map<String, Outcome> outcomes, Instant at) {
            Row r = checks.get(p + "/" + b);
            if (r == null || r.state == State.HELD) return false;
            r.state = State.HELD;
            r.outcomes = Map.copyOf(outcomes);
            return true;
        }

        @Override public Set<PackageId> held(TenantId t) {
            Set<PackageId> out = new LinkedHashSet<>();
            packages.keySet().forEach(p -> latest(t, p).filter(s -> s.state() == State.HELD).ifPresent(s -> out.add(p)));
            return out;
        }

        @Override public void recordDocuments(TenantId t, PackageId p, int b, List<DocumentResult> results) {
            documentRows.putIfAbsent(p + "/" + b, List.copyOf(results));
        }

        @Override public List<DocumentResult> documents(TenantId t, PackageId p, int b) {
            return documentRows.getOrDefault(p + "/" + b, List.of());
        }
    }
}
