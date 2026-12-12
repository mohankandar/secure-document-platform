package com.securedoc.platform.application.pipeline;

import com.securedoc.platform.application.footprint.CaseFootprintRecorder;
import com.securedoc.platform.application.footprint.FootprintEvent;
import com.securedoc.platform.domain.document.DocumentPackage;
import com.securedoc.platform.domain.pipeline.PipelineJobStatus;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0311: a delivery job that stops for good writes the case's DELIVERY_FAILED footprint row with the job's own state
 * change, in one transaction; a delivered case writes none.
 */
class DeliveryFailedFootprintTest {
    private final List<FootprintEvent> written = new ArrayList<>();
    private final AtomicInteger transactions = new AtomicInteger();

    private ExportJobFixture fixture() {
        ExportJobFixture f = new ExportJobFixture();
        f.service.withFootprint(new CaseFootprintRecorder(written::add, null, Clock.systemUTC()), work -> {
            transactions.incrementAndGet();
            work.run();
        });
        return f;
    }

    @Test
    void aJobThatStopsForGoodWritesTheFailedRowWithItsCodeInOneTransaction() {
        ExportJobFixture f = fixture();
        DocumentPackage pkg = f.caseReadyForExport();
        pkg.fail(); // no longer waiting for export: the job stops (LV-CFG-011)

        f.drain();

        assertEquals(PipelineJobStatus.STOPPED, f.jobOf(pkg).status());
        assertEquals(1, transactions.get());
        FootprintEvent row = written.getFirst();
        assertEquals(FootprintEvent.Kind.DELIVERY_FAILED, row.kind());
        assertEquals(pkg.id().value(), row.packageId());
        assertEquals("LV-CFG-011", row.about().get("code"));
        assertEquals(1, row.about().get("cycle"));
    }

    @Test
    void aDeliveredCaseWritesNoFailedRow() {
        ExportJobFixture f = fixture();
        f.caseReadyForExport();

        f.drain();

        assertEquals(0, transactions.get());
        assertTrue(written.stream().noneMatch(e -> e.kind() == FootprintEvent.Kind.DELIVERY_FAILED));
    }
}
