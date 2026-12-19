package com.securedoc.platform.infrastructure.intake;

import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.PdfIntakeValidationPort;
import com.securedoc.platform.infrastructure.pdf.PdfBoxTempFileSupport;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import com.securedoc.platform.domain.document.CaseLimits;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;

@Component
public class PdfBoxIntakeValidationAdapter implements PdfIntakeValidationPort {
    private static final Logger log = LoggerFactory.getLogger(PdfBoxIntakeValidationAdapter.class);

    static final String NOT_READABLE = "Uploaded content is not a valid readable PDF";
    static final String PASSWORD_PROTECTED = "Password-protected file. Send it through the API.";
    static final String NO_PAGES = "PDF must contain at least one page";
    static final String PAGE_TOO_LARGE = "A page is larger than 50 inches (127 cm) on a side";
    static final String XFA_ONLY = "The PDF is a form only one kind of viewer can show (XFA), which LexaVault can't read";

    @Override
    public PdfInfo inspect(InputStream content) {
        try (PdfBoxTempFileSupport.StagedPdf staged = PdfBoxTempFileSupport.stage(content, "lexavault-intake-")) {
            int pageCount = staged.document().getNumberOfPages();
            if (pageCount < 1) {
                log.info("PDF_INTAKE_REFUSED reasonCode=PDF_NO_PAGES");
                throw new ValidationException(LvErrorCode.INT_008, NO_PAGES);
            }
            for (PDPage page : staged.document().getPages()) {
                PDRectangle box = page.getMediaBox();
                float unit = Math.max(1f, page.getUserUnit());
                if (Math.max(Math.abs(box.getWidth()), Math.abs(box.getHeight())) * unit > CaseLimits.MAX_PAGE_SIDE_POINTS) {
                    log.info("PDF_INTAKE_REFUSED reasonCode=PDF_PAGE_TOO_LARGE");
                    throw new ValidationException(LvErrorCode.INT_008, PAGE_TOO_LARGE);
                }
            }
            // A form whose values are on no page can't be read: refused here, before it is taken in.
            if (com.securedoc.platform.infrastructure.pdf.XfaOnlyForm.is(staged.document())) {
                log.info("PDF_INTAKE_REFUSED reasonCode=PDF_XFA_ONLY");
                throw new ValidationException(LvErrorCode.INT_054, XFA_ONLY);
            }
            // What it holds that can act on its own, counted by kind for the intake audit; the delivered copy loses it.
            return new PdfInfo(pageCount, com.securedoc.platform.infrastructure.pdf.RiskyContent.in(staged.document()));
        } catch (IOException | RuntimeException e) {
            if (e instanceof ValidationException validationException) throw validationException;
            // Task 0023 #62: the PDFBox cause is no longer swallowed: its type and a code are logged (never its
            // message), and a password-protected file is told apart from a corrupt one.
            boolean encrypted = e instanceof InvalidPasswordException;
            log.info("PDF_INTAKE_REFUSED reasonCode={} exceptionType={}",
                    encrypted ? "PDF_PASSWORD_PROTECTED" : "PDF_UNREADABLE", e.getClass().getSimpleName());
            throw encrypted ? new ValidationException(LvErrorCode.INT_051, PASSWORD_PROTECTED)
                    : new ValidationException(LvErrorCode.INT_008, NOT_READABLE);
        }
    }
}
