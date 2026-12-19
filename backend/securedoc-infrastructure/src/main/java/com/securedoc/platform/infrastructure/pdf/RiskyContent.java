package com.securedoc.platform.infrastructure.pdf;

import com.securedoc.platform.application.port.out.PdfIntakeValidationPort;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.pdmodel.PDDocument;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * What a PDF holds that can act on its own when opened, counted by kind and never read: JavaScript, automatic actions
 * (an action when the file opens, the additional actions of a page, field or annotation, a program launched), embedded
 * files, and an XFA form. The file is taken in all the same; these are what the delivered copy loses
 * ({@code PdfOutputCleaner}) and what Verify refuses if left. Only the objects' keys are looked at, never a stream's
 * content, and at most {@link #MAX_OBJECTS} objects: past that the counts are what was seen.
 */
public final class RiskyContent {

    /** Objects looked at, at most: a file with more is counted as far as this. */
    static final int MAX_OBJECTS = 200_000;

    private static final COSName JAVASCRIPT = COSName.getPDFName("JavaScript");
    private static final COSName LAUNCH = COSName.getPDFName("Launch");
    private static final COSName XFA = COSName.getPDFName("XFA");

    private RiskyContent() {
    }

    public static PdfIntakeValidationPort.Risky in(PDDocument document) {
        int javascript = 0;
        int actions = 0;
        int embedded = 0;
        Set<COSBase> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<COSBase> next = new ArrayDeque<>();
        next.add(document.getDocumentCatalog().getCOSObject());
        COSBase info = document.getDocument().getTrailer().getDictionaryObject(COSName.INFO);
        if (info != null) next.add(info);
        while (!next.isEmpty() && seen.size() < MAX_OBJECTS) {
            COSBase value = next.pop();
            if (value instanceof COSObject reference) value = reference.getObject();
            if (value == null || !seen.add(value)) continue;
            if (value instanceof COSDictionary dictionary) {
                COSName kind = dictionary.getCOSName(COSName.S);
                if (JAVASCRIPT.equals(kind) || (kind == null && dictionary.containsKey(COSName.JS))) javascript++;
                if (LAUNCH.equals(kind)) actions++;
                if (dictionary.containsKey(COSName.OPEN_ACTION)) actions++;
                if (dictionary.getDictionaryObject(COSName.AA) instanceof COSDictionary additional) {
                    actions += additional.size();
                }
                if (dictionary.containsKey(COSName.EF)) embedded++;
                for (COSName key : dictionary.keySet()) {
                    // A page's parent is reached from the catalog anyway.
                    if (!COSName.PARENT.equals(key)) next.push(dictionary.getItem(key));
                }
            } else if (value instanceof COSArray array) {
                for (int i = 0; i < array.size(); i++) next.push(array.get(i));
            }
        }
        COSDictionary form = document.getDocumentCatalog().getCOSObject()
                .getCOSDictionary(COSName.ACRO_FORM);
        boolean xfa = form != null && form.containsKey(XFA);
        return new PdfIntakeValidationPort.Risky(javascript, actions, embedded, xfa);
    }
}
