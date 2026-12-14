package com.securedoc.platform.infrastructure.intake;

import com.securedoc.platform.application.port.out.OriginalPdfPagesPort;
import com.securedoc.platform.domain.document.Page;
import com.securedoc.platform.infrastructure.pdf.PdfBoxTempFileSupport;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Task 0151: opens a kept original with PDFBox (through a temp file, as intake does) and returns its pages, measured
 * as text extraction measures them (media box, rounded points). A file that doesn't open, is password-protected or
 * has no pages is named; the PDFBox cause is logged by type only, never its message.
 */
@Component
public class PdfBoxOriginalPdfPagesAdapter implements OriginalPdfPagesPort {

    private static final Logger log = LoggerFactory.getLogger(PdfBoxOriginalPdfPagesAdapter.class);

    @Override
    public Result read(InputStream content) {
        try (PdfBoxTempFileSupport.StagedPdf staged = PdfBoxTempFileSupport.stage(content, "lexavault-manual-")) {
            List<Page> pages = new ArrayList<>();
            int number = 0;
            for (PDPage page : staged.document().getPages()) {
                PDRectangle box = page.getMediaBox();
                pages.add(Page.of(++number, Math.max(0, Math.round(box.getWidth())), Math.max(0, Math.round(box.getHeight()))));
            }
            if (pages.isEmpty()) {
                log.info("MANUAL_ORIGINAL_REFUSED reasonCode=PDF_NO_PAGES");
                return Result.refused(Problem.NO_PAGES);
            }
            return Result.of(pages);
        } catch (InvalidPasswordException protectedFile) {
            log.info("MANUAL_ORIGINAL_REFUSED reasonCode=PDF_PASSWORD_PROTECTED");
            return Result.refused(Problem.PASSWORD_PROTECTED);
        } catch (IOException | RuntimeException damaged) {
            log.info("MANUAL_ORIGINAL_REFUSED reasonCode=PDF_UNREADABLE exceptionType={}", damaged.getClass().getSimpleName());
            return Result.refused(Problem.DAMAGED);
        }
    }
}
