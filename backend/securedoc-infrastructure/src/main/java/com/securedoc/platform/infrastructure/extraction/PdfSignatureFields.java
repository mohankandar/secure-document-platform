package com.securedoc.platform.infrastructure.extraction;

import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Task 0164 (owner D7): the places of a digital page's own signature fields (form fields of type {@code /Sig}), as
 * shares of the page, top-left. Ink inside one is a signature (fast path), whatever words stand near it. Places only:
 * nothing in a field is read.
 */
final class PdfSignatureFields {

    private static final int MAX_PARENTS = 32;

    private PdfSignatureFields() {
    }

    /** {left, top, width, height} per signature field widget on the page; none when the page has none. */
    static List<double[]> on(PDDocument document, int index) throws IOException {
        PDPage page = document.getPage(index);
        PDRectangle crop = page.getCropBox();
        float pw = crop.getWidth(), ph = crop.getHeight();
        if (pw <= 0 || ph <= 0) return List.of();
        List<double[]> fields = new ArrayList<>();
        for (PDAnnotation annotation : page.getAnnotations()) {
            if (!(annotation instanceof PDAnnotationWidget widget) || !signature(widget.getCOSObject())) continue;
            PDRectangle r = widget.getRectangle();
            if (r == null || r.getWidth() <= 0 || r.getHeight() <= 0) continue;
            double left = (r.getLowerLeftX() - crop.getLowerLeftX()) / pw;
            double top = (crop.getUpperRightY() - r.getUpperRightY()) / ph;
            fields.add(new double[]{left, top, r.getWidth() / pw, r.getHeight() / ph});
        }
        return fields;
    }

    /** The widget's field type, inherited from its parents as the PDF format allows, is a signature. */
    private static boolean signature(COSDictionary widget) {
        COSDictionary node = widget;
        for (int depth = 0; node != null && depth < MAX_PARENTS; depth++) {
            COSBase type = node.getDictionaryObject(COSName.FT);
            if (type != null) return COSName.SIG.equals(type);
            node = node.getCOSDictionary(COSName.PARENT);
        }
        return false;
    }
}
