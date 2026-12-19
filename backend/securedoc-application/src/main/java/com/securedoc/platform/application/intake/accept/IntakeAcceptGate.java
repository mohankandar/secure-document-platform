package com.securedoc.platform.application.intake.accept;

import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.command.UploadContent;
import com.securedoc.platform.application.port.out.FileScanPort;
import com.securedoc.platform.application.port.out.PdfIntakeValidationPort;
import com.securedoc.platform.application.port.out.WorkCopyPort;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.document.CaseLimits;
import com.securedoc.platform.domain.document.FileSizeLimit;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * The one list of checks a file passes before LexaVault takes it in, whatever source it came from, in this order:
 * <ol>
 *   <li>its type (a PDF only; each source keeps its own words for the refusal),</li>
 *   <li>not empty,</li>
 *   <li>its size: the source's limit when it has one, else the installation's,</li>
 *   <li>a PDF the server can open, with no password it cannot open (the PDF check), and its pages: at most
 *       {@link CaseLimits#MAX_PAGES_PER_FILE}, then the source's own page limit,</li>
 *   <li>the installation's antivirus, when one is set, on the file and on the file as received (fail closed).</li>
 * </ol>
 * The PDF check also counts what the file holds that can act on its own (JavaScript, automatic actions, embedded files,
 * XFA): never a refusal, it goes with the mark into the intake audit.
 * Each source calls it where it checks files today: the watched folder before it makes a case (all or nothing), machine
 * intake before it records the receipt, and the upload for a file that comes with no mark (the browser). A file that
 * passes comes back {@link Checked}: the same content, marked, so the upload does not check or scan it again. Only this
 * class can make the mark. The case's own limits (files per case, the licence, space) are not the file's, and stay
 * where they are.
 */
public final class IntakeAcceptGate {

    /** Who sent the file, for the type refusal's words; the code is the same. */
    public enum Source {
        UPLOAD("Only PDF files can be uploaded (application/pdf)"),
        MACHINE("Machine intake supports application/pdf only"),
        FOLDER("Only PDF files can be uploaded (application/pdf)");

        private final String typeRefusal;

        Source(String typeRefusal) {
            this.typeRefusal = typeRefusal;
        }
    }

    /**
     * The source's own limits, 0 when it has none.
     *
     * @param maxBytes the source's size limit (bytes); the installation's applies when this is 0 or larger
     * @param maxPages the source's page limit; only {@link CaseLimits#MAX_PAGES_PER_FILE} applies when this is 0
     */
    public record Limits(long maxBytes, int maxPages) {
        public static final Limits NONE = new Limits(0, 0);

        public Limits {
            if (maxBytes < 0 || maxPages < 0) throw new IllegalArgumentException("A limit is never below 0");
        }
    }

    /**
     * Where a virus found is recorded: the entity, the actor, and what the file was for (a case, or a folder drop not yet a
     * case). Never the file's name.
     */
    public record Audit(TenantId tenantId, ActorId actorId, String resourceType, String resourceId,
                        CorrelationId correlationId) {
        public Audit {
            Objects.requireNonNull(tenantId);
            Objects.requireNonNull(actorId);
            Objects.requireNonNull(resourceType);
            Objects.requireNonNull(resourceId);
            Objects.requireNonNull(correlationId);
        }
    }

    /**
     * A file that passed the gate: reads as the content it wraps. {@code asReceived} is the file as received that was
     * checked with it (null when none), so a mark never stands for a different pair.
     */
    public static final class Checked implements UploadContent, AutoCloseable {
        private final UploadContent content;
        private final UploadContent asReceived;
        private final PdfIntakeValidationPort.PdfInfo pdf;
        private final String sha256;
        private final WorkCopyPort.WorkCopy workCopy;

        private Checked(UploadContent content, UploadContent asReceived, PdfIntakeValidationPort.PdfInfo pdf,
                        String sha256, WorkCopyPort.WorkCopy workCopy) {
            this.content = content;
            this.asReceived = asReceived;
            this.pdf = pdf;
            this.sha256 = sha256;
            this.workCopy = workCopy;
        }

        /**
         * The SHA-256 (lower-case hex) of the bytes that were checked. Its taker compares this with its own checksum of
         * what it stores, and checks the file again when they differ (a file without a work copy that changed since).
         */
        public String sha256() {
            return sha256;
        }

        @Override
        public InputStream openStream() {
            return content.openStream();
        }

        @Override
        public long contentLength() {
            return content.contentLength();
        }

        /**
         * Deletes the work copy this file is read from, if the gate made one (a watched-folder file); else nothing. Its
         * taker closes it once the file is stored (or refused).
         */
        @Override
        public void close() {
            if (workCopy != null) workCopy.close();
        }

        /** The pages the PDF check counted. */
        public int pageCount() {
            return pdf.pageCount();
        }

        /** What the PDF check found it holds that can act on its own, by kind (for the intake audit). */
        public PdfIntakeValidationPort.Risky risky() {
            return pdf.risky();
        }
    }

    private final PdfIntakeValidationPort pdfCheck;
    private final FileSizeLimit installLimit;
    private final FileScanPort antivirus;
    private final AuditService audit;
    private WorkCopyPort workCopies;

    /**
     * Work copies for watched-folder files: such a file is read from its folder once, into the copy, and every check and
     * its taker read the copy only. Null: the file is read where it is (tests without a work folder).
     */
    public IntakeAcceptGate withWorkCopies(WorkCopyPort workCopies) {
        this.workCopies = workCopies;
        return this;
    }

    public IntakeAcceptGate(PdfIntakeValidationPort pdfCheck, FileSizeLimit installLimit, FileScanPort antivirus,
                            AuditService audit) {
        this.pdfCheck = Objects.requireNonNull(pdfCheck);
        this.installLimit = Objects.requireNonNull(installLimit);
        this.antivirus = antivirus == null ? FileScanPort.OFF : antivirus;
        this.audit = audit;
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is part of every Java runtime", e);
        }
    }

    /** Whether {@code content} passed this list of checks together with {@code asReceived}. */
    public static boolean marked(UploadContent content, UploadContent asReceived) {
        return content instanceof Checked checked && checked.asReceived == asReceived;
    }

    /**
     * Steps 1 to 3, which read nothing of the file: a source that has the file's declared type and length before it
     * reads it (machine intake, before its checksum) refuses early with the same codes and words.
     */
    public void checkDeclared(Source source, String mimeType, long length, Limits limits) {
        Objects.requireNonNull(source);
        Objects.requireNonNull(limits);
        // The upload takes the type exactly as sent, as it always has; a machine may send it in any case or spacing.
        boolean pdf = mimeType != null && (source == Source.MACHINE
                ? "application/pdf".equalsIgnoreCase(mimeType.strip()) : "application/pdf".equals(mimeType));
        if (!pdf) {
            // The type sent is never repeated.
            throw new ValidationException(LvErrorCode.INT_007, source.typeRefusal);
        }
        if (length < 1) {
            throw new ValidationException(LvErrorCode.INT_006, "The file is empty");
        }
        if (length > limitOf(limits)) throw tooLarge(limits);
    }

    private long limitOf(Limits limits) {
        return limits.maxBytes() > 0 ? installLimit.forSource(limits.maxBytes()) : installLimit.bytes();
    }

    private ValidationException tooLarge(Limits limits) {
        return new ValidationException(LvErrorCode.INT_004,
                limits.maxBytes() > 0 && limits.maxBytes() < installLimit.bytes()
                        ? "PDF size exceeds the configured source limit"
                        : "The file is larger than " + installLimit.shown());
    }

    /**
     * {@code in}, refused (LV-INT-004) on the read that would pass the size limit, before those bytes are handed on: a
     * file that grew since its size was checked is never copied past the limit.
     */
    private InputStream atMost(InputStream in, Limits limits) {
        long limit = limitOf(limits);
        return new FilterInputStream(in) {
            private long read;

            private int counted(int n) {
                if (n > 0) {
                    read += n;
                    if (read > limit) throw tooLarge(limits);
                }
                return n;
            }

            @Override public int read() throws IOException {
                int b = super.read();
                if (b >= 0) counted(1);
                return b;
            }

            @Override public int read(byte[] b, int off, int len) throws IOException {
                return counted(super.read(b, off, len));
            }

            @Override public long skip(long n) {
                return 0; // every byte is counted as read
            }
        };
    }

    /**
     * Every step, in order; the first that fails is thrown (a refusal: {@link ValidationException}; the antivirus not
     * answering: a retryable {@link TechnicalDependencyException}, so the file waits and is never let through).
     *
     * @param content    what is checked, stored and processed
     * @param asReceived the file as the source sent it, when {@code content} is its unlocked copy; else null
     * @return {@code content}, marked; a watched-folder file read from its work copy (close it once taken in)
     */
    public Checked check(Source source, String mimeType, UploadContent content, UploadContent asReceived, Limits limits,
                         Audit who) {
        Objects.requireNonNull(content);
        Objects.requireNonNull(who);
        checkDeclared(source, mimeType, content.contentLength(), limits);
        if (source != Source.FOLDER || workCopies == null) return checkAsIs(content, asReceived, limits, who, null);
        // A watched-folder file is read from its folder once: into the work copy, digested as it is copied, and never past
        // the size limit, should it have grown since its size was checked.
        MessageDigest digest = sha256Digest();
        WorkCopyPort.WorkCopy copy;
        try (InputStream in = new DigestInputStream(atMost(content.openStream(), limits), digest)) {
            copy = workCopies.copy(in);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read the file", e);
        }
        try {
            checkDeclared(source, mimeType, copy.contentLength(), limits); // what was read, should it have grown
            return checkAsIs(copy, asReceived, limits, who, new Copied(copy, HexFormat.of().formatHex(digest.digest())));
        } catch (RuntimeException e) {
            copy.close();
            throw e;
        }
    }

    private record Copied(WorkCopyPort.WorkCopy copy, String sha256) { }

    private Checked checkAsIs(UploadContent content, UploadContent asReceived, Limits limits, Audit who, Copied copied) {
        PdfIntakeValidationPort.PdfInfo pdf;
        MessageDigest digest = sha256Digest();
        try (InputStream raw = content.openStream()) {
            // The bytes the check reads are digested as they go; the check may not close the file under the digest.
            InputStream in = new DigestInputStream(new FilterInputStream(raw) {
                @Override public void close() { }
            }, digest);
            pdf = pdfCheck.inspect(in);
            in.transferTo(OutputStream.nullOutputStream()); // the rest, if the check stopped early
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read the file", e);
        }
        String sha256 = copied != null ? copied.sha256() : HexFormat.of().formatHex(digest.digest());
        int pages = pdf.pageCount();
        if (pages > CaseLimits.MAX_PAGES_PER_FILE) {
            // The case limit holds even when the source allows more; checked before the source's own.
            throw new ValidationException(LvErrorCode.INT_028,
                    "The PDF has more than " + CaseLimits.MAX_PAGES_PER_FILE + " pages");
        }
        if (limits.maxPages() > 0 && pages > limits.maxPages()) {
            throw new ValidationException(LvErrorCode.INT_009, "PDF page count exceeds the configured source limit");
        }
        if (antivirus.on()) {
            scan(content, who);
            if (asReceived != null) scan(asReceived, who);
        }
        return new Checked(content, asReceived, pdf, sha256, copied == null ? null : copied.copy());
    }

    /**
     * Step 5 alone, for a file the PDF check already passed where it came in and that is now taken in again without its
     * mark (a machine's file moved with a held batch to another case): scanned once more, the PDF not read again.
     */
    public void scan(UploadContent content, UploadContent asReceived, Audit who) {
        Objects.requireNonNull(content);
        Objects.requireNonNull(who);
        if (!antivirus.on()) return;
        scan(content, who);
        if (asReceived != null) scan(asReceived, who);
    }

    private void scan(UploadContent content, Audit who) {
        FileScanPort.Verdict verdict;
        try (InputStream stream = content.openStream()) {
            verdict = antivirus.scan(stream, content.contentLength());
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read the file", e);
        }
        switch (verdict.outcome()) {
            case CLEAN -> { }
            case INFECTED -> {
                // Kept even though the intake then rolls back. The threat's name only: never the file's name.
                if (audit != null) {
                    audit.recordDeniedIndependently(who.tenantId(), who.actorId(), AuditAction.DOCUMENT_VIRUS_FOUND,
                            who.resourceType(), who.resourceId(), who.correlationId(),
                            "code=" + LvErrorCode.INT_052.code() + " threat=" + verdict.threat());
                }
                throw new ValidationException(LvErrorCode.INT_052, "The antivirus found a virus in the file");
            }
            case NOT_SCANNED -> throw new TechnicalDependencyException(TechnicalDependency.ANTIVIRUS,
                    TechnicalFailureCode.ANTIVIRUS_UNAVAILABLE, true,
                    "The antivirus did not answer; the file was not taken in and can be sent again", null);
        }
    }
}
