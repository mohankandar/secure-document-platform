package com.securedoc.platform.infrastructure.intake;

import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.PdfDecryptionPort;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.infrastructure.pdf.PdfBoxTempFileSupport;
import com.securedoc.platform.infrastructure.pdf.SealedRandomAccess;
import com.securedoc.platform.infrastructure.pdf.SealedReplayableContent;
import com.securedoc.platform.infrastructure.pdf.WorkFolder;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

/** Task 0063: PDFBox decryption (RC4 and AES, user or owner password). Temporary files are removed on every path. */
@Component
public class PdfBoxDecryptionAdapter implements PdfDecryptionPort {
    private static final Logger log = LoggerFactory.getLogger(PdfBoxDecryptionAdapter.class);

    static final String WRONG_PASSWORD = "The password does not open this PDF";

    @Override
    public Optional<DecryptedPdf> decrypt(InputStream content, char[] password) {
        SealedReplayableContent output = null;
        boolean done = false;
        try (SealedRandomAccess staged = SealedRandomAccess.of(content, "lexavault-decrypt-in-")) {
            try (PDDocument document = Loader.loadPDF(staged, new String(password), null, null,
                    WorkFolder.pdfScratch())) {
                if (!document.isEncrypted()) return Optional.empty();
                document.setAllSecurityToBeRemoved(true);
                output = PdfBoxTempFileSupport.save(document, "lexavault-decrypt-out-");
            }
            Copy copy = new Copy(output);
            done = true;
            return Optional.of(copy);
        } catch (InvalidPasswordException wrong) {
            // Never the exception's message or the exception itself: only that it was refused.
            log.info("PDF_DECRYPTION_REFUSED reasonCode=PASSWORD_NOT_ACCEPTED");
            throw new ValidationException(LvErrorCode.INT_036, WRONG_PASSWORD);
        } catch (IOException | RuntimeException e) {
            log.info("PDF_DECRYPTION_REFUSED reasonCode=PDF_UNREADABLE exceptionType={}", e.getClass().getSimpleName());
            throw new ValidationException(LvErrorCode.INT_008, PdfBoxIntakeValidationAdapter.NOT_READABLE);
        } finally {
            if (!done && output != null) output.close();
        }
    }

    /** The decrypted copy, encrypted in the work folder with a key held only in memory. */
    private record Copy(SealedReplayableContent content) implements DecryptedPdf {
        @Override
        public InputStream openStream() {
            return content.openStream();
        }

        @Override
        public long contentLength() {
            return content.contentLength();
        }

        @Override
        public void close() {
            content.close();
        }
    }
}
