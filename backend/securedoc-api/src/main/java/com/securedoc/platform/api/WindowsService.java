package com.securedoc.platform.api;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.Supplier;

import org.springframework.context.ConfigurableApplicationContext;

/**
 * Task 0278 (design chat 7 Dec 06:58): LexaVault as a Windows service, run by Apache Commons Daemon's procrun
 * ({@code prunsrv.exe}, downloaded by the customer) in its {@code jvm} mode.
 *
 * <p>procrun calls the jar's launcher twice, on two threads of one Java process:
 * <ul>
 *   <li>at start with {@code --lexavault.service=start}: the app starts as with {@code java -jar}; then this method waits
 *   (procrun's rule: the start method returns only once the service is stopped), closes the app the graceful way of task
 *   0275 when told to stop, and returns;</li>
 *   <li>at stop with {@code --lexavault.service=stop}: the waiting start is told to stop, and this call returns at once. The
 *   app is not started a second time.</li>
 * </ul>
 * Each call goes through Spring Boot's launcher, which loads the app's classes in a class loader of its own, so the two
 * calls do not share this class's static fields. They meet on a {@link CountDownLatch} kept in the system properties (a
 * JDK class, the same object for every class loader).
 *
 * <p>If the app ends by itself (it did not start, or its context was closed without a stop from Windows), the process ends
 * with exit code 1, so that Windows counts a failure and its recovery settings restart the service.
 *
 * <p>Without either argument nothing here runs: {@code java -jar lexavault.jar} is unchanged.
 */
public final class WindowsService {

    /** The argument procrun passes (the scripts' {@code StartParams} and {@code StopParams}). */
    public static final String START = "--lexavault.service=start";
    public static final String STOP = "--lexavault.service=stop";

    /** Where the stop signal is kept: a system property holding a latch, shared by both of procrun's calls. */
    static final String STOP_SIGNAL = "lexavault.service.stop-signal";

    public enum Mode { NONE, START, STOP }

    private WindowsService() {
    }

    /** Which call this is. Both arguments, or one given twice, is refused: the service would not know what to do. */
    public static Mode mode(String[] args) {
        List<String> given = args == null ? List.of() : List.of(args);
        long starts = given.stream().filter(START::equals).count();
        long stops = given.stream().filter(STOP::equals).count();
        if (given.stream().anyMatch(a -> a.startsWith("--lexavault.service=") && !a.equals(START) && !a.equals(STOP))) {
            throw new IllegalArgumentException("SERVICE_MODE_UNKNOWN: --lexavault.service is start or stop");
        }
        if (starts + stops > 1) {
            throw new IllegalArgumentException("SERVICE_MODE_UNKNOWN: give --lexavault.service once");
        }
        return starts == 1 ? Mode.START : stops == 1 ? Mode.STOP : Mode.NONE;
    }

    /** The stop call: tells the waiting start to stop. A stop that comes while the app is still starting is kept. */
    public static void requestStop() {
        signal().countDown();
        System.out.println("SERVICE_STOP_REQUESTED");
    }

    /**
     * The start call, after the app started: waits for the stop call or for the app to end by itself, then closes the
     * app. Returns {@code true} when Windows asked for the stop, {@code false} when the app ended by itself.
     */
    public static boolean runUntilStopped(ConfigurableApplicationContext context) throws InterruptedException {
        CountDownLatch stop = signal();
        // The app ending by itself (its context closed by anything but the stop call) also ends the wait.
        CountDownLatch endedByItself = new CountDownLatch(1);
        context.addApplicationListener(event -> {
            if (event instanceof org.springframework.context.event.ContextClosedEvent) {
                endedByItself.countDown();
                stop.countDown();
            }
        });
        // A context the app is already closing counts as ended: Spring marks it closed, publishes ContextClosedEvent, and
        // clears "active" only after the beans are destroyed, so a listener added in between is never called while
        // isActive() still answers true (PR #81's CI: the start call then waited for ever).
        if (!context.isActive() || context.isClosed()) {
            endedByItself.countDown();
            stop.countDown();
        }
        System.out.println("SERVICE_STARTED");
        stop.await();
        boolean askedByWindows = endedByItself.getCount() == 1;
        if (context.isActive() && !context.isClosed()) {
            context.close(); // the graceful stop of task 0275: work in hand finishes, then the app ends
        }
        System.out.println(askedByWindows ? "SERVICE_STOPPED" : "SERVICE_ENDED_BY_ITSELF");
        return askedByWindows;
    }

    /**
     * The start call as a whole. {@code app} starts the app (as {@code java -jar} would); a failed start or an app that
     * ends by itself ends the process with exit code 1 through {@code exit}.
     */
    static void start(Supplier<ConfigurableApplicationContext> app, java.util.function.IntConsumer exit) {
        signal(); // made before the app starts, so a stop during the start is kept
        boolean stoppedByWindows;
        try {
            stoppedByWindows = runUntilStopped(app.get());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            stoppedByWindows = false;
        } catch (RuntimeException failedToStart) {
            System.err.println("SERVICE_START_FAILED " + failedToStart.getClass().getSimpleName());
            stoppedByWindows = false;
        }
        if (!stoppedByWindows) {
            exit.accept(1);
        }
    }

    static CountDownLatch signal() {
        return (CountDownLatch) System.getProperties().computeIfAbsent(STOP_SIGNAL, key -> new CountDownLatch(1));
    }

    /** For tests: forgets the stop signal of an earlier run in the same Java process. */
    static void reset() {
        System.getProperties().remove(STOP_SIGNAL);
    }
}
