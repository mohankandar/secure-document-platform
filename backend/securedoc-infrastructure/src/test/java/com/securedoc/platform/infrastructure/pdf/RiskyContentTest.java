package com.securedoc.platform.infrastructure.pdf;

import com.securedoc.platform.application.port.out.PdfIntakeValidationPort.Risky;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionJavaScript;
import org.apache.pdfbox.pdmodel.interactive.action.PDPageAdditionalActions;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** What a PDF holds that can act on its own, counted by kind at intake. */
class RiskyContentTest {

    @Test
    void aPlainPdfHoldsNothing() throws Exception {
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            Risky risky = counted(document);
            assertEquals(Risky.NONE, risky);
            assertFalse(risky.any());
        }
    }

    @Test
    void javaScriptActionsEmbeddedFilesAndXfaAreCountedByKind() throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            // A script when the file opens: one JavaScript, one automatic action.
            document.getDocumentCatalog().setOpenAction(new PDActionJavaScript("app.alert('made up');"));
            // A page that runs a script when it is opened: one more of each.
            PDPageAdditionalActions pageActions = new PDPageAdditionalActions();
            pageActions.setO(new PDActionJavaScript("void 0;"));
            page.setActions(pageActions);
            // One embedded file.
            PDEmbeddedFile file = new PDEmbeddedFile(document, new ByteArrayInputStream("made up".getBytes()));
            PDComplexFileSpecification spec = new PDComplexFileSpecification();
            spec.setFile("notes.txt");
            spec.setEmbeddedFile(file);
            PDEmbeddedFilesNameTreeNode tree = new PDEmbeddedFilesNameTreeNode();
            tree.setNames(Map.of("notes.txt", spec));
            PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
            names.setEmbeddedFiles(tree);
            document.getDocumentCatalog().setNames(names);
            // An XFA form beside its fields.
            PDAcroForm form = new PDAcroForm(document);
            form.getCOSObject().setItem(COSName.getPDFName("XFA"), new COSString("<xdp/>"));
            document.getDocumentCatalog().setAcroForm(form);

            Risky risky = counted(document);
            assertEquals(2, risky.javascript());
            assertEquals(2, risky.actions(), "the open action and the page's one additional action");
            assertEquals(1, risky.embeddedFiles());
            assertTrue(risky.xfa());
            assertEquals("javascript:2;actions:2;embeddedFiles:1;xfa:true", risky.detail(), "counts only, nothing of the file");
        }
    }

    /** Saved and read back, as intake reads a file. */
    private static Risky counted(PDDocument document) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        try (PDDocument read = org.apache.pdfbox.Loader.loadPDF(out.toByteArray())) {
            return RiskyContent.in(read);
        }
    }
}
