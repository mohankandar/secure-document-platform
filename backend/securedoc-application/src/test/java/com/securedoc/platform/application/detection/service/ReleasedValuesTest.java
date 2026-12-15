package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W10 (ssn-named-kind-quote; design chat 16:41): what detection let go is kept as page, box, kind and detector only, in
 * the page batch's file and in the document's file; a file written before carries none. Made-up values.
 */
class ReleasedValuesTest {

    private static final ReleasedValues.Release ONE = new ReleasedValues.Release(2, EntityType.SSN,
            BoundingBox.of(0.2, 0.3, 0.1, 0.02), "own-label-rule");

    @Test
    void theDocumentsFileIsWrittenAndReadBackAndHoldsNoDigits() throws Exception {
        var out = new ByteArrayOutputStream();
        ReleasedValues.write(new DataOutputStream(out), List.of(ONE));
        assertEquals(List.of(ONE), ReleasedValues.read(new DataInputStream(new ByteArrayInputStream(out.toByteArray()))));
        // A release holds its page, kind, box and detector, and nothing of the value (design chat 16:41).
        assertEquals(List.of("page", "kind", "box", "detector"), java.util.Arrays.stream(
                ReleasedValues.Release.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList());
    }

    @Test
    void aBatchFileCarriesItsReleasesAndOneWrittenBeforeHasNone() throws Exception {
        var out = new ByteArrayOutputStream();
        PageBatchFindings.write(new DataOutputStream(out),
                new PageBatchFindings.Result("stamp", 0, List.of(), List.of(), List.of(ONE)));
        var read = PageBatchFindings.read(new DataInputStream(new ByteArrayInputStream(out.toByteArray())));
        assertEquals(List.of(ONE), read.releases());

        // A file written before: everything up to the evidence section, no releases after it.
        var before = new ByteArrayOutputStream();
        PageBatchFindings.write(new DataOutputStream(before), new PageBatchFindings.Result("stamp", 0, List.of(), List.of()));
        byte[] all = before.toByteArray();
        byte[] old = java.util.Arrays.copyOf(all, all.length - 8); // the empty releases section: format + count
        assertTrue(PageBatchFindings.read(new DataInputStream(new ByteArrayInputStream(old))).releases().isEmpty());
    }

    @Test
    void aReleaseIsKeptWithItsBoxAndOneWithoutAPlaceIsNot() {
        String text = "Service Reference: 412-55-7310";
        PageText page = new PageText(1, 612, 792, text,
                List.of(new TextSpan(19, 30, 0.30, 0.10, 0.11, 0.02, 1.0)), TextExtractionPort.ExtractionSource.NATIVE_PDF_TEXT, 1.0);
        DetectedEntity placed = entity(19, 30);
        var kept = SensitiveDataDetectionService.releasesOf(List.of(placed), Map.of(1, page));
        assertEquals(1, kept.size());
        assertEquals(EntityType.SSN, kept.get(0).kind());
        assertEquals(0.30, kept.get(0).box().left(), 0.01, "the word's box, as the mapper pads it");
        PageText noPlaces = new PageText(1, 612, 792, text, List.of(), TextExtractionPort.ExtractionSource.NATIVE_PDF_TEXT, 1.0);
        assertTrue(SensitiveDataDetectionService.releasesOf(List.of(placed), Map.of(1, noPlaces)).isEmpty());
    }

    private static DetectedEntity entity(int start, int end) {
        return new DetectedEntity("SSN", 1, start, end, 0.9, "own-label-rule", "1");
    }
}
