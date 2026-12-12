package com.securedoc.platform.infrastructure.ocr.readingservice;

import com.securedoc.platform.application.processing.service.ReadingOutage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Task 0270 (owner 6 Dec 23:43, internal only): while the reading service is down, the app starts it again itself. Only
 * when its address is on this machine and the process to start is set ({@code securedoc.reading.python.restart.*}; the
 * development start script sets them, as it starts the service itself). At most {@code max-tries} tries per outage, at
 * least {@code min-seconds} apart; the count starts again when the service is back. The process gets no window (on
 * Windows {@code pythonw.exe} is used when it stands beside the {@code python.exe} given), writes to its log file, and
 * keeps running when the app stops. Its process number goes to {@code pid-file} and {@code marker-file}, as the start
 * script writes them, so the stop script stops it. Logged {@code READING_SERVICE_RESTART try= result=}: no path, no
 * argument.
 */
public final class ReadingServiceRestart implements ReadingOutage.Restart {
    private static final Logger log = LoggerFactory.getLogger(ReadingServiceRestart.class);
    private static final Set<String> THIS_MACHINE = Set.of("127.0.0.1", "localhost", "::1", "[::1]");

    /** Starts a process: the command, its folder and its log file; the process number back. Test seam. */
    @FunctionalInterface
    public interface Launcher {
        long start(List<String> command, File directory, File logFile) throws IOException;
    }

    /** The settings: the program, its folder, its arguments, its log, and the files that take its process number. */
    public record Settings(String python, String directory, String args, String logFile, String pidFile,
                           String markerFile, int maxTries, int minSeconds) {
        public Settings {
            maxTries = Math.max(0, maxTries);
            minSeconds = Math.max(1, minSeconds);
        }

        boolean set() {
            return python != null && !python.isBlank() && directory != null && !directory.isBlank();
        }
    }

    private final Settings settings;
    private final boolean local;
    private final Clock clock;
    private final Launcher launcher;
    private int tries;
    private Instant lastTry;

    public ReadingServiceRestart(Settings settings, String serviceUrl, Clock clock, Launcher launcher) {
        this.settings = Objects.requireNonNull(settings);
        this.local = onThisMachine(serviceUrl);
        this.clock = Objects.requireNonNull(clock);
        this.launcher = Objects.requireNonNull(launcher);
    }

    /** The restart the app uses: a real process, no window. */
    public static ReadingServiceRestart of(Settings settings, String serviceUrl) {
        return new ReadingServiceRestart(settings, serviceUrl, Clock.systemUTC(), ReadingServiceRestart::launch);
    }

    /** Whether it can ever start the service (logged at start-up). */
    public boolean enabled() {
        return settings.set() && local && settings.maxTries() > 0;
    }

    @Override
    public synchronized void whileDown() {
        if (!enabled() || tries >= settings.maxTries()) return;
        Instant now = clock.instant();
        if (lastTry != null && now.isBefore(lastTry.plusSeconds(settings.minSeconds()))) return;
        lastTry = now;
        tries++;
        try {
            long pid = launcher.start(command(), new File(settings.directory()), logFile());
            write(settings.pidFile(), pid);
            write(settings.markerFile(), pid);
            log.warn("READING_SERVICE_RESTART try={} of={} result=STARTED", tries, settings.maxTries());
        } catch (IOException | RuntimeException notStarted) {
            log.warn("READING_SERVICE_RESTART try={} of={} result=FAILED reason={}", tries, settings.maxTries(),
                    notStarted.getClass().getSimpleName());
        }
        if (tries >= settings.maxTries()) {
            log.warn("READING_SERVICE_RESTART_GIVEN_UP tries={}: cases wait until the service is started", tries);
        }
    }

    @Override
    public synchronized void back() {
        tries = 0;
        lastTry = null;
    }

    /** The command: the program (pythonw beside python on Windows) and the arguments, split on spaces. */
    List<String> command() {
        List<String> command = new ArrayList<>();
        command.add(windowless(settings.python()));
        if (settings.args() != null) {
            for (String part : settings.args().strip().split("\\s+")) if (!part.isEmpty()) command.add(part);
        }
        return command;
    }

    static String windowless(String python) {
        File given = new File(python);
        if (given.getName().equalsIgnoreCase("python.exe")) {
            File w = new File(given.getParentFile(), "pythonw.exe");
            if (w.isFile()) return w.getPath();
        }
        return python;
    }

    static boolean onThisMachine(String url) {
        if (url == null || url.isBlank()) return false;
        try {
            String host = URI.create(url.strip()).getHost();
            return host != null && THIS_MACHINE.contains(host.toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException notAnAddress) {
            return false;
        }
    }

    private File logFile() {
        return settings.logFile() == null || settings.logFile().isBlank() ? null : new File(settings.logFile());
    }

    private static void write(String file, long pid) {
        if (file == null || file.isBlank()) return;
        try {
            Files.writeString(Path.of(file), Long.toString(pid), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException notWritten) {
            log.warn("READING_SERVICE_RESTART_PID_NOT_WRITTEN reason={}", notWritten.getClass().getSimpleName());
        }
    }

    private static long launch(List<String> command, File directory, File logFile) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command).directory(directory);
        if (logFile != null) {
            File parent = logFile.getParentFile();
            if (parent != null) Files.createDirectories(parent.toPath());
            builder.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(logFile));
        } else {
            builder.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        }
        builder.redirectInput(ProcessBuilder.Redirect.from(new File(System.getProperty("os.name", "").toLowerCase(
                Locale.ROOT).contains("win") ? "NUL" : "/dev/null")));
        return builder.start().pid();
    }

    /** For the start-up line: whether a restart is set up, and why not. */
    public String describe() {
        if (!settings.set()) return "off";
        if (!local) return "off(not-this-machine)";
        return "on(tries=" + settings.maxTries() + ",minSeconds=" + settings.minSeconds() + ")";
    }

    /** Test seam. */
    int tries() {
        return tries;
    }
}
