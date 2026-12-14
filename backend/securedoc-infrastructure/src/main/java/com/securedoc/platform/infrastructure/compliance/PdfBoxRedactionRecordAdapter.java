package com.securedoc.platform.infrastructure.compliance;

import com.securedoc.platform.application.compliance.SensitiveTypeNames;
import com.securedoc.platform.application.port.out.RedactionRecordPdfPort;
import com.securedoc.platform.application.record.RedactionRecord;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Task 0294 (R7): a document's redaction record as a PDF, for an IT or Business Administrator to hand to an auditor.
 * US Letter, the compliance report's embedded IBM Plex fonts, built in memory and never stored. Every page carries the
 * record's SHA-256, so the paper copy can be matched to the stored record. Only what the record holds is printed: kinds,
 * pages, places, how found, decisions and checks; never a value, a file name or a name read from the document.
 */
@Component
public class PdfBoxRedactionRecordAdapter implements RedactionRecordPdfPort {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final float W = PDRectangle.LETTER.getWidth();
    private static final float H = PDRectangle.LETTER.getHeight();
    private static final float SIDE = 54f;
    private static final float TOP = 54f;
    private static final float FOOTER_Y = 36f;
    private static final float CONTENT_W = W - 2 * SIDE;
    private static final Color INK = new Color(0x15, 0x17, 0x1a);
    private static final Color MUTED = new Color(0x62, 0x68, 0x72);
    private static final Color RULE = new Color(0xe1, 0xe3, 0xe6);

    /** Plain words for the record's codes. */
    private static final Map<String, String> WORDS = Map.ofEntries(
            Map.entry("REMOVE_FULLY", "blacked out"),
            Map.entry("KEEP_LAST_FOUR", "last four kept"),
            Map.entry("HIDDEN", "Hidden"),
            Map.entry("NOT_HIDDEN", "Not hidden"),
            Map.entry("REMOVED_BY_PERSON", "Box removed by a person"),
            Map.entry("CONFIDENCE_POLICY", "the entity's confidence rule"),
            Map.entry("LOW_CONFIDENCE", "low confidence"),
            Map.entry("LOCATION_UNCERTAIN", "place uncertain"),
            Map.entry("POLICY_REVIEW", "policy says review"),
            Map.entry("PAGE_UNREADABLE", "page could not be read"),
            Map.entry("DOCUMENT_REDACTION_VERIFIED", "Redacted file verified (pages, every box covered, no covered value left in the text)"),
            Map.entry("DOCUMENT_FINAL_CHECK", "Final pattern check over every page"),
            Map.entry("DOCUMENT_SECOND_CHECK", "Second check"),
            Map.entry("SUCCESS", "passed"),
            Map.entry("TEXT", "the page's text (patterns with their checks, or the text model)"),
            Map.entry("SIGNATURE", "the signature finder"),
            Map.entry("VISION", "the AI reading the page picture"),
            Map.entry("PAGE_CHECK", "a person, on a page that could not be read"),
            Map.entry("READER_WORDS", "the words where it was read"),
            Map.entry("MODEL_BOX", "the picture reader's box, checked to lie on the page"),
            Map.entry("MATCHED_WORDS", "the matching words on the page"),
            Map.entry("LABEL_FIELD_AREA", "the field area after its label"),
            Map.entry("GENEROUS_COVER", "a wide cover"),
            Map.entry("PAGE", "the whole page"),
            Map.entry("NONE", "no place"),
            Map.entry("PERSON", "a person"));

    @Override
    public byte[] render(RedactionRecord record) {
        JsonNode body = JSON.readTree(record.body());
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDDocumentInformation info = new PDDocumentInformation();
            info.setTitle("Redaction record");
            info.setCreator("LexaVault");
            doc.setDocumentInformation(info);
            Writer w = new Writer(doc, new PdfBoxComplianceReportAdapter.Fonts(doc), record);
            w.write(body);
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String words(String code) {
        if (code == null || code.isBlank()) return "";
        return WORDS.getOrDefault(code, code);
    }

    private static String foundBy(String paths) {
        if (paths == null || paths.isBlank()) return "not recorded";
        List<String> parts = new ArrayList<>();
        for (String p : paths.split(",")) parts.add(words(p.strip()));
        return String.join(", ", parts);
    }

    static final class Writer {
        private final PDDocument doc;
        private final PdfBoxComplianceReportAdapter.Fonts f;
        private final RedactionRecord r;
        private final List<PDPage> pages = new ArrayList<>();
        private PDPageContentStream cs;
        private float y;

        Writer(PDDocument doc, PdfBoxComplianceReportAdapter.Fonts fonts, RedactionRecord record) {
            this.doc = doc;
            this.f = fonts;
            this.r = record;
        }

        void write(JsonNode body) throws IOException {
            newPage();
            line(f.semibold, 18f, INK, "Redaction record");
            y -= 6f;
            line(f.sans, 9f, MUTED, "What was hidden in this delivered document, how it was found, who or what decided it, and the checks on the file.");
            y -= 8f;
            pair("Case", r.packageId().toString());
            pair("Document", r.documentId().toString());
            pair("Delivery", "cycle " + r.exportCycle() + ", " + r.deliveredAt() + ", to " + r.destination());
            pair("Pages", r.pageCount() == null ? "not recorded" : r.pageCount().toString());
            // Task 0307 (R12): a migration case is not sent again by a live-only barcode rule.
            if (body.path("routing").asString("").equals("skipped: migration")) {
                pair("Split routing", "skipped: migration (" + body.path("routingRulesLeftOut").asInt() + " live-only rule"
                        + (body.path("routingRulesLeftOut").asInt() == 1 ? "" : "s") + " left out)");
            }
            pair("Delivered file", r.fileChecksumAlgorithm() + " " + r.fileChecksum() + " (" + r.fileSize() + " bytes)");
            pair("Record SHA-256", r.recordSha256());

            heading("Items");
            JsonNode items = body.path("items");
            if (items.isEmpty()) line(f.sans, 9.5f, INK, "Nothing was found to hide.");
            for (JsonNode it : items) {
                String kind = SensitiveTypeNames.name(it.path("kind").asString(""));
                String shown = it.path("shown").isNull() || it.path("shown").isMissingNode() ? ""
                        : " (" + words(it.path("shown").asString("")) + ")";
                wrap(f.medium, 9.5f, INK, "Page " + it.path("page").asInt() + " · " + kind + " · "
                        + words(it.path("outcome").asString("")) + shown);
                wrap(f.sans, 9f, MUTED, "    Found by " + foundBy(it.path("foundBy").asString(""))
                        + (it.path("method").isMissingNode() ? "" : ", placed by " + words(it.path("placed").asString(""))));
                wrap(f.sans, 9f, MUTED, "    " + decided(it));
                y -= 3f;
            }

            heading("Pages a person finished");
            JsonNode finished = body.path("pagesFinished");
            if (finished.isEmpty()) line(f.sans, 9.5f, INK, "None.");
            for (JsonNode p : finished) {
                wrap(f.sans, 9.5f, INK, "Page " + (p.path("page").isNull() ? "?" : p.path("page").asInt()) + " · "
                        + person(p) + " · " + p.path("at").asString(""));
            }

            heading("Checks on the delivered file");
            JsonNode checks = body.path("checks");
            if (checks.isEmpty()) line(f.sans, 9.5f, INK, "Not recorded.");
            for (JsonNode c : checks) {
                wrap(f.medium, 9.5f, INK, words(c.path("check").asString("")) + ": " + words(c.path("result").asString("")));
                List<String> facts = new ArrayList<>();
                c.path("facts").properties().forEach(e -> facts.add(e.getKey() + " " + e.getValue().asString("")));
                if (!facts.isEmpty()) wrap(f.mono, 8.5f, MUTED, "    " + String.join(" · ", facts));
                wrap(f.sans, 9f, MUTED, "    " + c.path("at").asString(""));
            }
            y -= 10f;
            wrap(f.sans, 8.5f, MUTED, "A document whose checks fail is never delivered, so it never has a record. "
                    + "'Not recorded' means the fact was not kept when the document was processed (before records were kept).");
            close();
            decorate();
        }

        private String decided(JsonNode it) {
            String by = it.path("decidedBy").asString("");
            return switch (by) {
                case "AUTOMATIC" -> "Decided automatically by " + words(it.path("rule").asString("")) + ", "
                        + it.path("decidedAt").asString("");
                case "PERSON" -> "Decided by " + person(it) + ", " + it.path("decidedAt").asString("")
                        + (it.path("heldReason").isNull() || it.path("heldReason").isMissingNode() ? ""
                        : "; held because: " + words(it.path("heldReason").asString("")));
                default -> "Who decided: not recorded";
            };
        }

        private static String person(JsonNode n) {
            String name = n.path("person").isNull() || n.path("person").isMissingNode() ? null : n.path("person").asString("");
            if (name != null && !name.isBlank()) return name;
            String id = n.path("personId").asString("");
            return id.isBlank() ? "a person" : "a person (id " + id + ")";
        }

        private void heading(String text) throws IOException {
            ensure(40f);
            y -= 14f;
            line(f.semibold, 12f, INK, text);
            cs.setStrokingColor(RULE);
            cs.moveTo(SIDE, y + 4f);
            cs.lineTo(W - SIDE, y + 4f);
            cs.stroke();
            y -= 4f;
        }

        private void pair(String label, String value) throws IOException {
            ensure(14f);
            text(cs, f.medium, 9.5f, MUTED, SIDE, y, f.safe(f.medium, label));
            List<String> lines = split(f.mono, 9f, value, CONTENT_W - 110f);
            for (String l : lines) {
                ensure(13f);
                text(cs, f.mono, 9f, INK, SIDE + 110f, y, l);
                y -= 13f;
            }
        }

        private void line(PDType0Font font, float size, Color color, String text) throws IOException {
            ensure(size + 5f);
            text(cs, font, size, color, SIDE, y, f.safe(font, text));
            y -= size + 5f;
        }

        private void wrap(PDType0Font font, float size, Color color, String text) throws IOException {
            for (String l : split(font, size, text, CONTENT_W)) {
                ensure(size + 4f);
                text(cs, font, size, color, SIDE, y, l);
                y -= size + 4f;
            }
        }

        private List<String> split(PDType0Font font, float size, String text, float width) {
            String safe = f.safe(font, text);
            List<String> out = new ArrayList<>();
            StringBuilder cur = new StringBuilder();
            for (String word : safe.split(" ", -1)) {
                String next = cur.isEmpty() ? word : cur + " " + word;
                if (f.width(font, size, next) > width && !cur.isEmpty()) {
                    out.add(cur.toString());
                    cur = new StringBuilder(word);
                } else {
                    cur = new StringBuilder(next);
                }
            }
            if (!cur.isEmpty()) out.add(cur.toString());
            if (out.isEmpty()) out.add("");
            return out;
        }

        private void newPage() throws IOException {
            close();
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            pages.add(page);
            cs = new PDPageContentStream(doc, page);
            y = H - TOP;
        }

        private void close() throws IOException {
            if (cs != null) {
                cs.close();
                cs = null;
            }
        }

        private void ensure(float height) throws IOException {
            if (y - height < FOOTER_Y + 24f) newPage();
        }

        private void decorate() throws IOException {
            int total = pages.size();
            for (int i = 0; i < total; i++) {
                try (PDPageContentStream s = new PDPageContentStream(doc, pages.get(i),
                        PDPageContentStream.AppendMode.APPEND, true, true)) {
                    String left = f.safe(f.sans, "Redaction record · SHA-256 " + r.recordSha256());
                    String right = "Page " + (i + 1) + " of " + total;
                    text(s, f.sans, 7.5f, MUTED, SIDE, FOOTER_Y + 10f, left);
                    text(s, f.sans, 7.5f, MUTED, SIDE, FOOTER_Y,
                            "Created by LexaVault · contains no values, file names or names read from the document");
                    text(s, f.sans, 7.5f, MUTED, W - SIDE - f.width(f.sans, 7.5f, right), FOOTER_Y, right);
                }
            }
        }

        private static void text(PDPageContentStream s, PDType0Font font, float size, Color color, float x, float y,
                                 String safeText) throws IOException {
            s.beginText();
            s.setFont(font, size);
            s.setNonStrokingColor(color);
            s.newLineAtOffset(x, y);
            s.showText(safeText);
            s.endText();
        }
    }
}
