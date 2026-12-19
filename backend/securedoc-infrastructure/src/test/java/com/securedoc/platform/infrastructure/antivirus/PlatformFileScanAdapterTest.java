package com.securedoc.platform.infrastructure.antivirus;

import com.documentplatform.integration.IntegrationCode;
import com.documentplatform.integration.scan.FileScanner;
import com.documentplatform.integration.scan.ScanResult;
import com.securedoc.platform.application.port.out.FileScanPort;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/** platform-core's scanner answers, as LexaVault takes them: only CLEAN is clean (fail closed). */
class PlatformFileScanAdapterTest {

    private static FileScanner answering(Supplier<ScanResult> answer) {
        return new FileScanner() {
            @Override public ScanResult scan(InputStream content, long length) { return answer.get(); }
            @Override public Health health() { return null; }
            @Override public String kind() { return "fake"; }
        };
    }

    private static FileScanPort.Verdict scan(FileScanner scanner) {
        return new PlatformFileScanAdapter(scanner).scan(new ByteArrayInputStream(new byte[] {1}), 1);
    }

    @Test
    void cleanIsClean() {
        assertEquals(FileScanPort.Outcome.CLEAN, scan(answering(ScanResult::clean)).outcome());
    }

    @Test
    void infectedCarriesTheThreatName() {
        FileScanPort.Verdict verdict = scan(answering(() -> ScanResult.infected("Test.Signature-1")));
        assertEquals(FileScanPort.Outcome.INFECTED, verdict.outcome());
        assertEquals("Test.Signature-1", verdict.threat());
    }

    @Test
    void aFailedScanAThrownFailureOrNoAnswerIsNotScanned() {
        IntegrationCode anyCode = IntegrationCode.values()[0];
        assertEquals(FileScanPort.Outcome.NOT_SCANNED, scan(answering(() -> ScanResult.failed(anyCode))).outcome());
        assertEquals(FileScanPort.Outcome.NOT_SCANNED, scan(answering(() -> {
            throw new IllegalStateException("connection refused");
        })).outcome());
        assertEquals(FileScanPort.Outcome.NOT_SCANNED, scan(answering(() -> null)).outcome());
    }
}
