package com.securedoc.platform.api.config.roles;

import com.securedoc.platform.application.extraction.service.TextExtractionService;
import com.securedoc.platform.application.port.in.ExtractDocumentTextUseCase;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.ChecksumPort;
import com.securedoc.platform.application.port.out.DocumentRepository;
import com.securedoc.platform.application.port.out.DomainEventPublisher;
import com.securedoc.platform.application.port.out.PackageRepository;
import com.securedoc.platform.application.port.out.ProcessingLockPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.service.AuditService;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * Task C3 (design chat 11 Dec 19:48): the readers' wiring, moved from ApplicationServiceConfig unchanged. Text extraction
 * (with page routing, task 0064), the platform's reading engine (0218, 0263), and how the work waits for the reading
 * service: busy (0297) and down (0270). The staged processing service in ApplicationServiceConfig uses the three helpers.
 */
@org.springframework.context.annotation.Configuration
public class ReadersConfig {

    // --- Text extraction service ---

    @Bean
    public ExtractDocumentTextUseCase extractDocumentTextUseCase(
            DocumentRepository documentRepository,
            PackageRepository packageRepository,
            ArtifactRepository artifactRepository,
            StoragePort storagePort,
            TextExtractionPort textExtractionPort,
            ChecksumPort checksumPort,
            ProcessingLockPort processingLockPort,
            DomainEventPublisher eventPublisher,
            AuditService auditService,
            com.securedoc.platform.application.port.out.PageRouteRepository pageRouteRepository,
            TenantRedactionPolicyRepository tenantRedactionPolicyRepository,
            com.securedoc.platform.application.port.out.PageReadingStampPort readingStamps,
            @org.springframework.beans.factory.annotation.Value(
                    com.securedoc.platform.application.settings.DetectionSettings.SAVED_READING_VALUE) boolean savedReading) {
        // Task 0064: the pages are routed while their text is read.
        TextExtractionService service = new TextExtractionService(
                documentRepository, packageRepository, artifactRepository,
                storagePort, textExtractionPort, checksumPort,
                processingLockPort, eventPublisher, auditService,
                new TextExtractionService.PageRouting(pageRouteRepository, tenantRedactionPolicyRepository));
        // Each page of the original read once and kept with the case (default off).
        return savedReading ? service.withSavedReadings(new com.securedoc.platform.application.reading.SavedReadings(
                pageReadingFiles(artifactRepository, storagePort, checksumPort), readingStamps)) : service;
    }

    /** The document's page readings, stored like its other files (encrypted with the customer's key). */
    public static com.securedoc.platform.application.reading.PageReadingFiles pageReadingFiles(
            ArtifactRepository artifacts, StoragePort storage, ChecksumPort checksums) {
        return new com.securedoc.platform.application.reading.PageReadingFiles(
                new com.securedoc.platform.application.pipeline.PageBatchFiles(artifacts, storage, checksums));
    }

    /**
     * Task 0218 (owner 4 Dec 20:40): the platform's reading, {@code securedoc.reading.engine} (STANDARD by default), and
     * the reading service's address. Logged once at start-up; a name other than the two stops the start (fail closed).
     * PYTHON with no address still starts: every page is then read the standard way and logs READING_FALLBACK.
     */
    public static com.securedoc.platform.application.reading.ReadingEngine readingEngine(String name, String serviceUrl) {
        var engine = com.securedoc.platform.application.reading.ReadingEngine.of(name);
        boolean service = serviceUrl != null && !serviceUrl.isBlank();
        var log = org.slf4j.LoggerFactory.getLogger(ReadersConfig.class);
        if (engine == com.securedoc.platform.application.reading.ReadingEngine.PYTHON && !service) {
            log.warn("READING_ENGINE engine=PYTHON service=NOT_CONFIGURED: every page is read the standard way "
                    + "(securedoc.reading.python.url)");
        } else {
            log.info("READING_ENGINE engine={} service={}", engine, service ? serviceUrl.strip() : "none");
            // Task 0263 (owner 6 Dec 18:13): whether the service answers now, UP or DOWN; DOWN is a loud warning. The
            // app starts either way: every page is then read the standard way until the service answers.
            if (engine == com.securedoc.platform.application.reading.ReadingEngine.PYTHON && service) {
                boolean up = new com.securedoc.platform.api.monitoring.ReadingServiceCheck(serviceUrl).check().code()
                        == com.documentplatform.monitoring.MonitoringCode.MON_WORKING;
                if (up) {
                    log.info("READING_SERVICE state=UP service={}", serviceUrl.strip());
                } else {
                    log.warn("""

                            ************************************************************************
                            READING_SERVICE state=DOWN service={}
                            The Python reading service does not answer. Cases wait until it does
                            (task 0270; the app starts it again where it can, and goes on by itself).
                            Start it (Start-LexaVault-Local.ps1 does) or see docs/install/READING-SERVICE.md.
                            ************************************************************************""",
                            serviceUrl.strip());
                }
            }
        }
        return engine;
    }

    public static com.securedoc.platform.application.processing.service.ReadingBusyWait readingBusyWait(
            org.springframework.core.env.Environment settings) {
        // Task 0297 (design chat 9 Dec 01:10): a busy reading service makes the job wait, then fail closed (LV-PRC-012).
        // Internal switch, on by default; off = a page not read while the service answers fails at once, as before.
        // A wrong value stops the start (fail closed); logged once: READING_BUSY_WAIT_SETTING.
        String enabled = settings.getProperty("securedoc.reading.busy-wait.enabled", "true").strip();
        if (!enabled.equals("true") && !enabled.equals("false")) {
            throw new IllegalStateException("securedoc.reading.busy-wait.enabled must be true or false");
        }
        com.securedoc.platform.application.processing.service.ReadingBusyWait busyWait;
        try {
            busyWait = com.securedoc.platform.application.processing.service.ReadingBusyWait.of(Boolean.parseBoolean(enabled),
                    settings.getProperty("securedoc.reading.busy-wait.delays",
                            com.securedoc.platform.application.processing.service.ReadingBusyWait.DEFAULT_DELAYS));
        } catch (IllegalArgumentException wrong) {
            throw new IllegalStateException("securedoc.reading.busy-wait.delays: " + wrong.getMessage());
        }
        org.slf4j.LoggerFactory.getLogger(ReadersConfig.class).info("READING_BUSY_WAIT_SETTING {}", busyWait.describe());
        return busyWait;
    }

    /**
     * Task 0270 (owner 6 Dec 23:43, "Python reader only"; 7 Dec 07:13, the standard fallback removed): with the Python
     * reading, a page it does not read is never read the standard way: the work waits while the service is down
     * ({@link com.securedoc.platform.application.processing.service.ReadingOutage}; its check is the one IT monitoring
     * uses), and the app starts the service again where it can
     * ({@link com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceRestart}). PYTHON with no address stops the start
     * (fail closed), and so does the removed {@code securedoc.reading.standard-fallback=true}: a setting that no longer
     * does anything is never taken silently. Logged once: {@code READING_OUTAGE_SETTING probeSeconds= restart=}.
     */
    public static com.securedoc.platform.application.processing.service.ReadingOutage readingOutage(String engineName,
            String serviceUrl, org.springframework.core.env.Environment settings) {
        var log = org.slf4j.LoggerFactory.getLogger(ReadersConfig.class);
        if (Boolean.parseBoolean(settings.getProperty("securedoc.reading.standard-fallback", "false").strip())) {
            throw new IllegalStateException("securedoc.reading.standard-fallback was removed (task 0270, owner 7 Dec): "
                    + "a page the reading service does not read is never read the standard way; remove the setting");
        }
        var engine = com.securedoc.platform.application.reading.ReadingEngine.of(engineName);
        boolean python = engine == com.securedoc.platform.application.reading.ReadingEngine.PYTHON;
        boolean service = serviceUrl != null && !serviceUrl.isBlank();
        if (python && !service) {
            throw new IllegalStateException("securedoc.reading.engine=PYTHON needs securedoc.reading.python.url "
                    + "(task 0270: no page is read the standard way instead)");
        }
        long probeSeconds = Math.max(5, settings.getProperty("securedoc.reading.outage.probe-seconds", Long.class, 15L));
        if (!python) {
            log.info("READING_OUTAGE_SETTING probeSeconds={} restart=off", probeSeconds);
            return com.securedoc.platform.application.processing.service.ReadingOutage.never();
        }
        String prefix = "securedoc.reading.python.restart.";
        var restart = com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceRestart.of(
                new com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceRestart.Settings(
                        settings.getProperty(prefix + "python", ""), settings.getProperty(prefix + "directory", ""),
                        settings.getProperty(prefix + "args", ""), settings.getProperty(prefix + "log-file", ""),
                        settings.getProperty(prefix + "pid-file", ""), settings.getProperty(prefix + "marker-file", ""),
                        settings.getProperty(prefix + "max-tries", Integer.class, 3),
                        settings.getProperty(prefix + "min-seconds", Integer.class, 60)), serviceUrl);
        log.info("READING_OUTAGE_SETTING probeSeconds={} restart={}", probeSeconds,
                restart.describe());
        String url = serviceUrl.strip();
        String expectedEngine = readingServiceEngine(url, settings.getProperty("securedoc.reading.python.engine", "doctr"),
                new com.securedoc.platform.api.monitoring.ReadingServiceCheck(url).answeredEngine());
        return new com.securedoc.platform.application.processing.service.ReadingOutage(
                () -> new com.securedoc.platform.api.monitoring.ReadingServiceCheck(url, expectedEngine).check().code()
                        != com.documentplatform.monitoring.MonitoringCode.MON_WORKING,
                java.time.Clock.systemUTC(), Duration.ofSeconds(probeSeconds)).withRestart(restart);
    }

    /**
     * Task C1 (design chat 11 Dec 19:48, R4/R6): the reading engine the service must run
     * ({@code securedoc.reading.python.engine}, doctr by default), checked once at start against what the service
     * answers now ({@code answered}; null when it does not answer yet: the app starts it, and every page's answer is
     * checked anyway). Blank, or a service already up with another engine, stops the start (fail closed): a customer's
     * install never reads with an engine no proof ran. Logged once: {@code READING_SERVICE_ENGINE expected= answered=}.
     */
    public static String readingServiceEngine(String serviceUrl, String expected, String answered) {
        var log = org.slf4j.LoggerFactory.getLogger(ReadersConfig.class);
        if (expected == null || expected.isBlank()) {
            throw new IllegalStateException("securedoc.reading.python.engine is empty: say which reading engine the "
                    + "reading service must run (doctr)");
        }
        String engine = expected.strip();
        if (answered != null && !com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceClient.sameEngine(engine, answered)) {
            throw new IllegalStateException("the reading service at " + serviceUrl + " runs the engine '" + answered
                    + "', not '" + engine + "' (securedoc.reading.python.engine): start it with --engine " + engine
                    + " (docs/install/READING-SERVICE.md)");
        }
        log.info("READING_SERVICE_ENGINE expected={} answered={}", engine, answered == null ? "none-yet" : answered);
        return engine;
    }
}
