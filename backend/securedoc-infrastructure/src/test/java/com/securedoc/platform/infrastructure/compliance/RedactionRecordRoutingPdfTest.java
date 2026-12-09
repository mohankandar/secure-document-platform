package com.securedoc.platform.infrastructure.compliance;

import com.securedoc.platform.application.record.RedactionRecord;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0307 (R12): the record's PDF says when split routing was skipped for a migration case; a live record does not. */
class RedactionRecordRoutingPdfTest {
    private static RedactionRecord record(String extra) {
        String body = "{\"format\":1,\"case\":\"c\",\"document\":\"d\",\"cycle\":1,\"pages\":2" + extra
                + ",\"items\":[],\"pagesFinished\":[],\"checks\":[]}";
        return new RedactionRecord(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, 2,
                "ab".repeat(32), "SHA-256", 10L, "LOCAL_FOLDER", Instant.parse("2026-12-09T10:00:00Z"), 1, body,
                "cd".repeat(32), Instant.parse("2026-12-09T10:00:01Z"));
    }

    private static String text(RedactionRecord r) throws Exception {
        try (PDDocument doc = Loader.loadPDF(new PdfBoxRedactionRecordAdapter().render(r))) {
            return new PDFTextStripper().getText(doc);
        }
    }

    @Test
    void aMigrationRecordSaysRoutingSkippedAndALiveOneDoesNot() throws Exception {
        String migration = text(record(",\"routing\":\"skipped: migration\",\"routingRulesLeftOut\":2"));
        assertTrue(migration.contains("Split routing"), migration);
        assertTrue(migration.contains("skipped: migration (2 live-only rules left out)"), migration);
        assertFalse(text(record("")).contains("Split routing"));
    }
}
