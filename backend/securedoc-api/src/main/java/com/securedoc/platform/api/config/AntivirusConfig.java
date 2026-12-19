package com.securedoc.platform.api.config;

import com.documentplatform.integration.scan.ClamdScanner;
import com.documentplatform.integration.scan.FileScanner;
import com.documentplatform.integration.scan.IcapScanner;
import com.documentplatform.integration.scan.ScannerAddress;
import com.documentplatform.outbound.AddressGuard;
import com.documentplatform.outbound.Installation;
import com.securedoc.platform.application.port.out.FileScanPort;
import com.securedoc.platform.infrastructure.antivirus.PlatformFileScanAdapter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.boot.convert.DurationStyle;

import java.time.Duration;
import java.util.Locale;

/**
 * The installation's antivirus ({@value #KIND}: off, clamd or icap), asked about every file of every source before it
 * is taken in. Off unless set. The app does not start with a kind it doesn't know, or a scanner without its host or
 * port: a file must never be taken in unscanned because a setting was mistyped.
 */
@Configuration
public class AntivirusConfig {

    public static final String KIND = "securedoc.intake.antivirus.kind";
    static final String HOST = "securedoc.intake.antivirus.host";
    static final String PORT = "securedoc.intake.antivirus.port";
    static final String TIMEOUT = "securedoc.intake.antivirus.timeout";
    static final String ICAP_SERVICE = "securedoc.intake.antivirus.icap-service";
    static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(60);
    static final String DEFAULT_ICAP_SERVICE = "avscan";

    @Bean
    public FileScanPort fileScanPort(Environment environment, Installation installation) {
        FileScanner scanner = scanner(environment, new AddressGuard(installation.allowInternalAddresses()));
        return scanner == null ? FileScanPort.OFF : new PlatformFileScanAdapter(scanner);
    }

    /** The scanner the settings name; null when the antivirus is off. */
    static FileScanner scanner(Environment environment, AddressGuard guard) {
        String kind = kind(environment);
        if (kind.equals("off")) return null;
        String host = environment.getProperty(HOST, "").strip();
        if (host.isEmpty()) throw new IllegalStateException(HOST + " is required when " + KIND + " is " + kind);
        String portValue = environment.getProperty(PORT, "").strip();
        int port;
        try {
            port = Integer.parseInt(portValue);
        } catch (NumberFormatException notANumber) {
            throw new IllegalStateException(PORT + " is required when " + KIND + " is " + kind + " (1 to 65535)");
        }
        if (port < 1 || port > 65535) throw new IllegalStateException(PORT + " must be 1 to 65535");
        String timeoutValue = environment.getProperty(TIMEOUT, "").strip();
        Duration timeout = timeoutValue.isEmpty() ? DEFAULT_TIMEOUT : DurationStyle.detectAndParse(timeoutValue);
        if (timeout.isZero() || timeout.isNegative()) throw new IllegalStateException(TIMEOUT + " must be above 0");
        ScannerAddress address = new ScannerAddress(host, port, timeout);
        if (kind.equals("clamd")) return new ClamdScanner(address, guard);
        String service = environment.getProperty(ICAP_SERVICE, "").strip();
        return new IcapScanner(address, service.isEmpty() ? DEFAULT_ICAP_SERVICE : service, guard);
    }

    /** off, clamd or icap; none set is off. */
    public static String kind(Environment environment) {
        String kind = environment.getProperty(KIND, "").strip().toLowerCase(Locale.ROOT);
        if (kind.isEmpty()) return "off";
        if (!kind.equals("off") && !kind.equals("clamd") && !kind.equals("icap")) {
            throw new IllegalStateException(KIND + " must be off, clamd or icap");
        }
        return kind;
    }
}
