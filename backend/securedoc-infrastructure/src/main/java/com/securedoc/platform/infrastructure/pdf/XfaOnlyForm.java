package com.securedoc.platform.infrastructure.pdf;

import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget;

import java.io.IOException;

/**
 * A form that exists only as XFA (made by the viewer, not drawn on the pages) can't be read: its values are not on any
 * page. A form that has both XFA and ordinary fields is read by its fields. One rule for intake, which refuses such a
 * file before it is taken in, and for processing, which stops a document taken in before intake checked it.
 */
public final class XfaOnlyForm {

    private XfaOnlyForm() {
    }

    /** True for an XFA form with no field shown on a page, a form marked as made by the viewer, or one whose pages can't be read. */
    public static boolean is(PDDocument document) {
        var catalog = document.getDocumentCatalog();
        var form = catalog.getAcroForm(null);
        if (form == null || form.getXFA() == null) return false;
        boolean shownField = false;
        for (PDPage page : document.getPages()) {
            try {
                shownField |= page.getAnnotations().stream().anyMatch(PDAnnotationWidget.class::isInstance);
            } catch (IOException unreadable) {
                return true;
            }
        }
        boolean madeByTheViewer = catalog.getCOSObject().getBoolean(COSName.getPDFName("NeedsRendering"), false);
        return madeByTheViewer || !shownField;
    }
}
