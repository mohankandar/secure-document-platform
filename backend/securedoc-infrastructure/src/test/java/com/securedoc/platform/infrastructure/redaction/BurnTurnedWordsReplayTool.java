package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;
import com.securedoc.platform.infrastructure.extraction.PdfBoxTextExtractionAdapter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.TreeSet;

/**
 * W10 (3b) replay tool, development only (never in CI: it needs {@code -Dbtw.replay=<list of trace.json files>}). For each
 * page, the OCR reading of the redacted picture before the finished-text check (the nearest the trace keeps to the
 * burn's own OCR, which is not traced) is written as the finished page's hidden text with burn-turned-words off
 * and on, read back as the final check reads a finished page, and given to the rules. Written out: for each value the
 * rules cover or hold, its kind, decision and a digest of its digits (never a value).
 */
@EnabledIfSystemProperty(named = "btw.replay", matches = ".+")
class BurnTurnedWordsReplayTool {

    @Test
    void replay() throws Exception {
        ObjectMapper json = new ObjectMapper();
        StringBuilder out = new StringBuilder();
        for (String line : Files.readAllLines(Path.of(System.getProperty("btw.replay")))) {
            if (line.isBlank()) continue;
            JsonNode steps = json.readTree(Files.readString(Path.of(line.strip()))).path("steps");
            JsonNode burn = null;
            for (JsonNode s : steps) {
                if (s.path("step").asString("").equals("finalCheck.reading.finishedTextLayer")) break;
                if (s.path("step").asString("").equals("reading.ocr")) burn = s.path("data");
            }
            if (burn == null) continue;
            List<String> rows = new ArrayList<>();
            for (JsonNode r : burn.path("rows")) rows.add(r.asString(""));
            String text = String.join("\n", rows);
            List<OcrPort.OcrTextSpan> spans = new ArrayList<>();
            for (JsonNode w : burn.path("words")) {
                JsonNode at = w.path("at");
                JsonNode b = w.path("box");
                spans.add(new OcrPort.OcrTextSpan(at.get(0).asInt(), at.get(1).asInt(), b.get(0).asDouble(),
                        b.get(1).asDouble(), b.get(2).asDouble(), b.get(3).asDouble(),
                        Math.max(0, Math.min(1, w.path("confidence").asDouble(0.9)))));
            }
            OcrPort.OcrPageOutput ocr = new OcrPort.OcrPageOutput(text, spans, 0.9);
            float width = burn.path("size").get(0).asFloat();
            float height = burn.path("size").get(1).asFloat();
            for (boolean on : new boolean[]{false, true}) {
                out.append(on ? "ON " : "OFF ").append(line.strip()).append('\n');
                for (String hit : hits(ocr, width, height, on)) out.append("  ").append(hit).append('\n');
            }
        }
        Files.writeString(Path.of(System.getProperty("btw.out")), out.toString());
    }

    private static TreeSet<String> hits(OcrPort.OcrPageOutput ocr, float width, float height, boolean on) throws Exception {
        PdfBoxBurnFlatRedactionAdapter burn = new PdfBoxBurnFlatRedactionAdapter();
        burn.burnTurnedWords(on);
        byte[] pdf;
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(new PDRectangle(width, height));
            doc.addPage(page);
            burn.addInvisibleText(doc, page, ocr);
            doc.save(bytes);
            pdf = bytes.toByteArray();
        }
        PageText read = new PdfBoxTextExtractionAdapter().extract(new java.io.ByteArrayInputStream(pdf), "application/pdf")
                .pages().get(0);
        TreeSet<String> hits = new TreeSet<>();
        for (DetectedEntity e : new LocalRuleBasedDetectionAdapter()
                .detect(List.of(new PageInput(1, read.text(), read.spans()))).entities()) {
            String value = read.text().substring(e.startOffset(), Math.min(e.endOffset(), read.text().length()));
            String digits = value.replaceAll("\\D", "");
            String digest = digits.isEmpty() ? "-" : HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(digits.getBytes(StandardCharsets.UTF_8))).substring(0, 12);
            hits.add(e.entityType() + " " + (e.reasonCode() == null ? "COVER" : "PERSON:" + e.reasonCode()) + " " + digest);
        }
        return hits;
    }
}
