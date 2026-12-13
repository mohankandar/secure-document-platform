package com.securedoc.platform.api.debug;

import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.domain.error.LvErrorCode;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Task 0181 (owner 09:40): switches the development debug trace on at start ({@code lexavault.debug.trace}, off by
 * default). Only the local profile may have it on: with any other profile the start is refused (LV-CFG-001), so a
 * production install can never write page text or values. On, the start says so loudly; what is written and where is in
 * {@link DebugTraceWriter}. Only test-set cases are traced unless {@code lexavault.debug.trace-other-cases}.
 */
@Component
public final class DebugTraceSetup {

    private static final Logger log = LoggerFactory.getLogger(DebugTraceSetup.class);

    private final Environment environment;
    private final boolean trace;
    private final boolean otherCases;
    private final String traceDir;
    private final WorkerTraceText.Run run;
    private final String fullCases;
    private boolean installedHere;

    public DebugTraceSetup(Environment environment,
                           @Value("${lexavault.debug.trace:false}") boolean trace,
                           @Value("${lexavault.debug.trace-other-cases:false}") boolean otherCases,
                           @Value("${lexavault.debug.trace-dir:.run/debug}") String traceDir,
                           @Value("${lexavault.debug.trace-run:unknown}") String traceRun,
                           @Value("${lexavault.debug.trace-build:unknown}") String traceBuild,
                           @Value("${lexavault.debug.trace-full-cases:*}") String traceFullCases) {
        this.environment = Objects.requireNonNull(environment, "environment");
        this.trace = trace;
        this.otherCases = otherCases;
        this.traceDir = traceDir == null || traceDir.isBlank() ? ".run/debug" : traceDir.trim();
        // Task 0350: owner-run names the run and its build for each page's worker trace.
        this.run = new WorkerTraceText.Run(traceRun == null || traceRun.isBlank() ? "unknown" : traceRun.trim(),
                traceBuild == null || traceBuild.isBlank() ? "unknown" : traceBuild.trim());
        // Task 0350 (design chat 13 Dec 13:42): owner-run --trace keeps the full 0181 bundle only for --trace-full cases.
        this.fullCases = traceFullCases == null ? DebugTraceWriter.ALL_CASES : traceFullCases.trim();
    }

    @PostConstruct
    void start() {
        if (!trace) {
            if (otherCases) log.info("DEBUG_TRACE_OFF reasonCode=TRACE_NOT_ON otherCasesIgnored=true");
            return;
        }
        if (!environment.acceptsProfiles(Profiles.of("local"))) {
            throw new IllegalStateException(LvErrorCode.CFG_001.code()
                    + ": lexavault.debug.trace is on, and it is allowed only with the local profile (development). "
                    + "Switch it off (LEXAVAULT_DEBUG_TRACE=false) and start again.");
        }
        DebugTraceWriter writer = new DebugTraceWriter(Path.of(traceDir), run, fullCases);
        DebugTrace.install(writer, otherCases);
        installedHere = true;
        // Loud on purpose (the only line that names where the trace goes; it carries no value).
        log.warn("DEBUG_TRACE_ON profile=local cases={} fullBundle={} directory={} reasonCode=DEVELOPMENT_ONLY",
                otherCases ? "ALL" : "TEST_SETS_ONLY", fullCases.isEmpty() ? "none" : fullCases, writer.root());
        System.out.println();
        System.out.println("**********************************************************************************");
        System.out.println("*  DEBUG TRACE IS ON (lexavault.debug.trace, task 0181). Development only.       *");
        System.out.println("*  " + (otherCases ? "EVERY case" : "Test-set cases") + " write page text, values, images and AI answers to:");
        System.out.println("*  " + writer.root());
        System.out.println("*  Do not upload real documents while it is on.                                  *");
        System.out.println("**********************************************************************************");
        System.out.println();
    }

    @PreDestroy
    void stop() {
        if (installedHere) DebugTrace.uninstall();
    }
}
