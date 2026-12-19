package com.securedoc.platform.application.intake.accept;

import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Audit;
import com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Limits;
import com.securedoc.platform.application.intake.accept.IntakeAcceptGate.Source;
import com.securedoc.platform.application.intake.command.UploadContent;
import com.securedoc.platform.application.port.out.AuditPort;
import com.securedoc.platform.application.port.out.FileScanPort;
import com.securedoc.platform.application.port.out.PdfIntakeValidationPort;
import com.securedoc.platform.application.port.out.WorkCopyPort;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.audit.AuditRecord;
import com.securedoc.platform.domain.document.CaseLimits;
import com.securedoc.platform.domain.document.FileSizeLimit;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The one list of file checks every source uses: its order, its words, its mark. */
class IntakeAcceptGateTest {

    private static final String PDF = "application/pdf";

    private final List<String> steps = new ArrayList<>();
    private final List<AuditRecord> kept = new ArrayList<>();
    private final Audit who = new Audit(TenantId.generate(), ActorId.generate(), "WatchedFolderDrop", "folder/drop-1",
            CorrelationId.generate());

    private PdfIntakeValidationPort pages(int count) {
        return in -> {
            steps.add("pdf");
            return new PdfIntakeValidationPort.PdfInfo(count);
        };
    }

    private FileScanPort antivirus(FileScanPort.Verdict answer) {
        return new FileScanPort() {
            @Override public boolean on() { return true; }
            @Override public Verdict scan(InputStream content, long length) {
                steps.add("scan");
                return answer;
            }
        };
    }

    private IntakeAcceptGate gate(int pageCount, FileScanPort scan) {
        AuditPort audit = new AuditPort() {
            @Override public void record(AuditRecord record) { throw new AssertionError("never in the transaction"); }
            @Override public void recordIndependently(AuditRecord record) { kept.add(record); }
        };
        return new IntakeAcceptGate(pages(pageCount), new FileSizeLimit(1000), scan, new AuditService(audit));
    }

    private static UploadContent file(int bytes) {
        return new UploadContent() {
            @Override public InputStream openStream() { return new ByteArrayInputStream(new byte[bytes]); }
            @Override public long contentLength() { return bytes; }
        };
    }

    private static LvErrorCode refusal(Runnable check) {
        return assertThrows(ValidationException.class, check::run).lvCode();
    }

    @Test
    void theChecksRunInOrderAndAPassingFileComesBackMarked() {
        UploadContent content = file(10);
        IntakeAcceptGate.Checked checked = gate(3, antivirus(FileScanPort.Verdict.clean()))
                .check(Source.FOLDER, PDF, content, null, Limits.NONE, who);
        assertEquals(List.of("pdf", "scan"), steps, "the PDF check, then the antivirus");
        assertEquals(3, checked.pageCount());
        assertEquals(10, checked.contentLength(), "reads as the file it marks");
        assertTrue(IntakeAcceptGate.marked(checked, null));
        assertFalse(IntakeAcceptGate.marked(content, null), "only the gate makes the mark");
    }

    @Test
    void aMarkStandsOnlyForThePairItWasCheckedWith() {
        UploadContent unlocked = file(10);
        UploadContent received = file(12);
        IntakeAcceptGate.Checked checked = gate(1, antivirus(FileScanPort.Verdict.clean()))
                .check(Source.MACHINE, PDF, unlocked, received, Limits.NONE, who);
        assertEquals(List.of("pdf", "scan", "scan"), steps, "the unlocked copy and the file as received are both scanned");
        assertTrue(IntakeAcceptGate.marked(checked, received));
        assertFalse(IntakeAcceptGate.marked(checked, null));
        assertFalse(IntakeAcceptGate.marked(checked, file(12)), "another file as received is not the one checked");
    }

    @Test
    void theTypeIsRefusedFirstInEachSourcesOwnWordsWithOneCode() {
        IntakeAcceptGate gate = gate(1, FileScanPort.OFF);
        ValidationException upload = assertThrows(ValidationException.class,
                () -> gate.check(Source.UPLOAD, "image/png", file(0), null, Limits.NONE, who));
        assertEquals(LvErrorCode.INT_007, upload.lvCode(), "before the empty file");
        assertEquals("Only PDF files can be uploaded (application/pdf)", upload.getMessage());
        ValidationException machine = assertThrows(ValidationException.class,
                () -> gate.check(Source.MACHINE, "text/plain", file(10), null, Limits.NONE, who));
        assertEquals(LvErrorCode.INT_007, machine.lvCode());
        assertEquals("Machine intake supports application/pdf only", machine.getMessage());
        assertEquals(LvErrorCode.INT_007, refusal(() -> gate.check(Source.UPLOAD, "APPLICATION/PDF", file(10), null,
                Limits.NONE, who)), "the upload takes the type exactly as sent, as before");
        assertNotNull(gate.check(Source.MACHINE, " Application/PDF ", file(10), null, Limits.NONE, who),
                "a machine may send it in any case");
        assertTrue(steps.stream().filter("pdf"::equals).count() == 1, "a refused type is never read");
    }

    @Test
    void anEmptyFileAndATooLargeOneAreRefusedBeforeTheFileIsRead() {
        IntakeAcceptGate gate = gate(1, antivirus(FileScanPort.Verdict.clean()));
        assertEquals(LvErrorCode.INT_006, refusal(() -> gate.check(Source.UPLOAD, PDF, file(0), null, Limits.NONE, who)));
        ValidationException install = assertThrows(ValidationException.class,
                () -> gate.check(Source.UPLOAD, PDF, file(1001), null, Limits.NONE, who));
        assertEquals(LvErrorCode.INT_004, install.lvCode());
        assertEquals("The file is larger than 1000 bytes", install.getMessage());
        ValidationException source = assertThrows(ValidationException.class,
                () -> gate.check(Source.MACHINE, PDF, file(600), null, new Limits(500, 0), who));
        assertEquals(LvErrorCode.INT_004, source.lvCode());
        assertEquals("PDF size exceeds the configured source limit", source.getMessage());
        assertEquals(LvErrorCode.INT_004, refusal(() -> gate.check(Source.MACHINE, PDF, file(1001), null,
                new Limits(5000, 0), who)), "a source's limit never raises the installation's");
        assertTrue(steps.isEmpty(), "nothing read, nothing scanned");
    }

    @Test
    void theCasePageLimitComesBeforeTheSourcesAndBothBeforeTheAntivirus() {
        assertEquals(LvErrorCode.INT_028, refusal(() -> gate(CaseLimits.MAX_PAGES_PER_FILE + 1,
                antivirus(FileScanPort.Verdict.clean())).check(Source.MACHINE, PDF, file(10), null, new Limits(0, 5), who)));
        assertEquals(LvErrorCode.INT_009, refusal(() -> gate(6, antivirus(FileScanPort.Verdict.clean()))
                .check(Source.MACHINE, PDF, file(10), null, new Limits(0, 5), who)));
        assertEquals(List.of("pdf", "pdf"), steps, "a file refused for its pages is never sent to the antivirus");
    }

    @Test
    void aVirusIsRefusedAndKeptInTheAuditAgainstWhatTheFileWasForNeverItsName() {
        assertEquals(LvErrorCode.INT_052, refusal(() -> gate(1, antivirus(FileScanPort.Verdict.infected("Test.Sig-1")))
                .check(Source.FOLDER, PDF, file(10), null, Limits.NONE, who)));
        assertEquals(1, kept.size(), "in a transaction of its own");
        AuditRecord record = kept.getFirst();
        assertEquals(AuditAction.DOCUMENT_VIRUS_FOUND, record.action());
        assertEquals("WatchedFolderDrop", record.resourceType());
        assertEquals("code=LV-INT-052 threat=Test.Sig-1", record.detail());
    }

    @Test
    void anAntivirusThatDoesNotAnswerMakesTheFileWaitAndIsNoRefusal() {
        TechnicalDependencyException waits = assertThrows(TechnicalDependencyException.class, () ->
                gate(1, antivirus(FileScanPort.Verdict.notScanned())).check(Source.UPLOAD, PDF, file(10), null,
                        Limits.NONE, who));
        assertEquals(TechnicalFailureCode.ANTIVIRUS_UNAVAILABLE, waits.failureCode());
        assertTrue(waits.retryable());
        assertTrue(kept.isEmpty());
    }

    @Test
    void withNoAntivirusSetNothingIsScannedAndTheScanStepAloneDoesNothing() {
        IntakeAcceptGate gate = gate(1, FileScanPort.OFF);
        gate.check(Source.UPLOAD, PDF, file(10), null, Limits.NONE, who);
        gate.scan(file(10), file(12), who);
        assertEquals(List.of("pdf"), steps);
    }

    @Test
    void theScanStepAloneScansBothCopiesAndNeverReadsThePdf() {
        gate(1, antivirus(FileScanPort.Verdict.clean())).scan(file(10), file(12), who);
        assertEquals(List.of("scan", "scan"), steps);
    }

    /** An in-memory work copy, counting what is still open. */
    private final List<String> openCopies = new ArrayList<>();

    private WorkCopyPort workCopies() {
        return in -> {
            byte[] bytes = in.readAllBytes();
            String name = "copy-" + openCopies.size();
            openCopies.add(name);
            return new WorkCopyPort.WorkCopy() {
                @Override public InputStream openStream() { return new ByteArrayInputStream(bytes); }
                @Override public long contentLength() { return bytes.length; }
                @Override public void close() { openCopies.remove(name); }
            };
        };
    }

    @Test
    void aFolderFileIsReadFromItsFolderOnceAndEverythingAfterReadsItsCopy() throws Exception {
        byte[][] onDisk = {"first bytes".getBytes()};
        int[] diskReads = {0};
        UploadContent folderFile = new UploadContent() {
            @Override public InputStream openStream() { diskReads[0]++; return new ByteArrayInputStream(onDisk[0]); }
            @Override public long contentLength() { return onDisk[0].length; }
        };
        IntakeAcceptGate.Checked checked = gate(1, antivirus(FileScanPort.Verdict.clean())).withWorkCopies(workCopies())
                .check(Source.FOLDER, PDF, folderFile, null, Limits.NONE, who);
        assertEquals(1, diskReads[0], "copied once; the PDF check and the scan read the copy");
        assertEquals(List.of("pdf", "scan"), steps);
        assertEquals(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest("first bytes".getBytes())), checked.sha256());

        onDisk[0] = "changed on disk".getBytes();
        try (InputStream in = checked.openStream()) {
            assertArrayEquals("first bytes".getBytes(), in.readAllBytes(), "what was checked, whatever the folder holds now");
        }
        assertEquals(1, diskReads[0]);
        assertEquals(1, openCopies.size());
        checked.close();
        assertTrue(openCopies.isEmpty(), "closing the mark deletes its copy");
    }

    @Test
    void aRefusedFolderFilesCopyIsDeletedAndOtherSourcesAreNotCopied() {
        assertEquals(LvErrorCode.INT_028, refusal(() -> gate(CaseLimits.MAX_PAGES_PER_FILE + 1, FileScanPort.OFF)
                .withWorkCopies(workCopies()).check(Source.FOLDER, PDF, file(10), null, Limits.NONE, who)));
        assertTrue(openCopies.isEmpty());

        UploadContent upload = file(10);
        IntakeAcceptGate.Checked checked = gate(1, FileScanPort.OFF).withWorkCopies(workCopies())
                .check(Source.UPLOAD, PDF, upload, null, Limits.NONE, who);
        assertTrue(openCopies.isEmpty(), "an upload already comes as the server's own copy");
        checked.close();
    }

    @Test
    void aFolderFileThatGrewAfterItsSizeWasCheckedIsNeverCopiedPastTheLimit() {
        java.io.ByteArrayOutputStream copied = new java.io.ByteArrayOutputStream();
        WorkCopyPort recording = in -> {
            in.transferTo(copied); // as the sealed copy writes: what it is handed, chunk by chunk
            throw new AssertionError("the copy never ends for a file past the limit");
        };
        UploadContent grew = new UploadContent() {
            @Override public InputStream openStream() { return new ByteArrayInputStream(new byte[50_000]); }
            @Override public long contentLength() { return 10; } // its size when it was checked
        };
        assertEquals(LvErrorCode.INT_004, refusal(() -> gate(1, FileScanPort.OFF).withWorkCopies(recording)
                .check(Source.FOLDER, PDF, grew, null, Limits.NONE, who)));
        assertTrue(copied.size() <= 1000, "copied " + copied.size() + " bytes; the limit is 1000");
        assertEquals(List.of(), steps, "never read as a PDF");
    }
}
