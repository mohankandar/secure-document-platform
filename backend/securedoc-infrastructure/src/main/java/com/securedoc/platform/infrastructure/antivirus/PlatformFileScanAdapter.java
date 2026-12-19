package com.securedoc.platform.infrastructure.antivirus;

import com.documentplatform.integration.scan.FileScanner;
import com.documentplatform.integration.scan.ScanResult;
import com.securedoc.platform.application.port.out.FileScanPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.Objects;

/**
 * The installation's antivirus through platform-core's {@link FileScanner} (clamd or ICAP). Any failure of the scanner,
 * a thrown one included, is "not scanned": the file is never taken as clean without the antivirus's answer.
 */
public final class PlatformFileScanAdapter implements FileScanPort {

    private static final Logger log = LoggerFactory.getLogger(PlatformFileScanAdapter.class);

    private final FileScanner scanner;

    public PlatformFileScanAdapter(FileScanner scanner) {
        this.scanner = Objects.requireNonNull(scanner);
    }

    @Override
    public Verdict scan(InputStream content, long length) {
        ScanResult result;
        try {
            result = scanner.scan(content, length);
        } catch (RuntimeException failure) {
            log.warn("ANTIVIRUS_SCAN_FAILED kind={} exceptionType={}", scanner.kind(), failure.getClass().getSimpleName());
            return Verdict.notScanned();
        }
        if (result == null || result.verdict() == null) return Verdict.notScanned();
        return switch (result.verdict()) {
            case CLEAN -> Verdict.clean();
            case INFECTED -> Verdict.infected(result.threat());
            case SCAN_FAILED -> {
                log.warn("ANTIVIRUS_SCAN_FAILED kind={} code={}", scanner.kind(), result.code());
                yield Verdict.notScanned();
            }
        };
    }

    /** The antivirus's kind, for the start-up line. */
    public String kind() {
        return scanner.kind();
    }
}
