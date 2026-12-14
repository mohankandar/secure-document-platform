package com.securedoc.platform.application.redaction.service;

import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Confidence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Design chat 14 Dec 11:48 (B's 11:46): the development trace lists each page's covers with the step that made them, so a
 * round's wrong cover can be traced (the NV authorization code and the ACH card expiry had no box in the page trace).
 * Kind, box, kept digits and step only; never a value. Nothing when tracing is off.
 */
class TraceRedactionTargetsTest {
    private static final TenantId TENANT = TenantId.generate();
    private final List<String> written = new ArrayList<>();
    private final DebugTrace.Sink sink = (target, entries, images, boxes) -> {
        for (DebugTrace.Entry e : entries) {
            if (e.step().equals("redaction.targets")) written.add(e.page() + " " + e.data());
        }
    };

    @AfterEach
    void off() {
        DebugTrace.uninstall();
    }

    @Test
    @DisplayName("each cover with its step: a finding (kind, detector), a turned-line copy, a same-page copy; no value")
    void eachCoverWithItsStep() {
        Finding ssn = finding(EntityType.SSN, "own-label-rule");
        RedactionTarget own = RedactionTarget.of(1, 0.1, 0.1, 0.2, 0.02);
        RedactionTarget turned = RedactionTarget.of(1, 0.8, 0.3, 0.02, 0.2);
        RedactionTarget copy = RedactionTarget.of(2, 0.1, 0.5, 0.2, 0.02);
        DebugTrace.install(sink, false);
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("ts1w-13", "a.pdf"), true)) {
            DocumentRedactionService.traceTargets("FINAL", List.of(ssn), List.of(own), List.of(own, turned),
                    List.of(own, turned, copy));
        }
        assertEquals(3, written.size(), written.toString());
        assertTrue(written.get(0).startsWith("1 ") && written.get(0).contains("kind=SSN")
                && written.get(0).contains("step=finding:own-label-rule") && written.get(0).contains("keptDigits=0"),
                written.get(0));
        assertTrue(written.get(1).contains("step=turnedLineCopy"), written.get(1));
        assertTrue(written.get(2).startsWith("2 ") && written.get(2).contains("step=samePageCopy"), written.get(2));
        assertTrue(written.stream().noneMatch(w -> w.contains("value")), written.toString());
    }

    @Test
    @DisplayName("tracing off: nothing is recorded")
    void offRecordsNothing() {
        DebugTrace.install(sink, false);
        DocumentRedactionService.traceTargets("FINAL", List.of(), List.of(), List.of(),
                List.of(RedactionTarget.of(1, 0.1, 0.1, 0.2, 0.02)));
        assertEquals(List.of(), written);
    }

    private static Finding finding(EntityType type, String detector) {
        return Finding.create(TENANT, DocumentId.generate(), type,
                FindingLocation.withBounds(1, 0, 9, BoundingBox.of(0.1, 0.1, 0.2, 0.02)), Confidence.of(0.95),
                new DetectorSource(detector, "1"), FindingOrigin.of(DetectionPath.TEXT, List.of()));
    }
}
