package com.securedoc.platform.application.debug;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;

/**
 * Task 0181 (owner 09:40): the development debug trace. Off, it does nothing: nothing is installed, every call returns at
 * once and nothing is kept. On (local profile only, {@code lexavault.debug.trace}; the API refuses any other profile),
 * a scope per pipeline job gathers what happened on each page, values included: OCR words, the page as routed and as
 * straightened, AI and vision requests and answers, each proposal and decision, the final check's reading. When the
 * scope closes the {@link Sink} writes it to the development bundle ({@code .run/debug}). Normal logs are untouched and
 * keep codes only (round 7, D4).
 *
 * <p>The scope belongs to the thread that runs the job. Work handed to another thread takes the scope with it through
 * {@link #carry(Callable)}.</p>
 */
public final class DebugTrace {

    /** Page 0 holds what belongs to the whole document (an AI request covering several pages). */
    public static final int DOCUMENT = 0;

    /** One thing that happened on a page. {@code data} holds plain values: text, numbers, booleans, lists and maps. */
    public record Entry(int page, String step, Map<String, Object> data, Instant at) {
        public Entry {
            Objects.requireNonNull(step);
            data = data == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(data));
        }
    }

    /** A picture of a page (PNG). */
    public record Image(int page, String name, byte[] png) {
        public Image {
            Objects.requireNonNull(name);
            Objects.requireNonNull(png);
        }
    }

    /** A box drawn on the page picture: {@code layer} found, covered, person, vision, final-check. Places 0-1. */
    public record Box(int page, String layer, String label, double left, double top, double width, double height) {
        public Box {
            Objects.requireNonNull(layer);
        }
    }

    /** Where a scope is written: the case (contract number or case id) and the file. */
    public record Target(String caseRef, String file) {
        public Target {
            Objects.requireNonNull(caseRef);
            Objects.requireNonNull(file);
        }
    }

    /** Writes a closed scope (the API's development writer; tests use their own). */
    public interface Sink {
        void write(Target target, List<Entry> entries, List<Image> images, List<Box> boxes);
    }

    private static volatile Sink sink;
    private static volatile boolean otherCases;
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();

    private DebugTrace() {
    }

    /** Switches the trace on (the API at start, local profile only). {@code otherCases}: also cases not from a test set. */
    public static void install(Sink writer, boolean traceOtherCases) {
        otherCases = traceOtherCases;
        sink = Objects.requireNonNull(writer);
    }

    /** Switches the trace off. */
    public static void uninstall() {
        sink = null;
        otherCases = false;
    }

    public static boolean installed() {
        return sink != null;
    }

    /** True while a scope is open on this thread: only then is anything gathered. */
    public static boolean on() {
        return sink != null && CURRENT.get() != null;
    }

    /**
     * Opens the scope for one job on this thread. {@code testSet}: the case came from a test set (its drop names its
     * {@code test_source}); other cases are traced only with {@code lexavault.debug.trace-other-cases}. Off, or not
     * wanted, or a scope already open on this thread (its entries then go to that one): a scope that does nothing.
     */
    public static Scope open(Target target, boolean testSet) {
        if (sink == null || target == null || CURRENT.get() != null || (!testSet && !otherCases)) return Scope.NONE;
        Scope scope = new Scope(target);
        CURRENT.set(scope);
        return scope;
    }

    /** Records one thing that happened on {@code page} ({@link #DOCUMENT} for the whole document). */
    public static void record(int page, String step, Map<String, Object> data) {
        Scope scope = CURRENT.get();
        if (sink == null || scope == null) return;
        synchronized (scope) {
            scope.entries.add(new Entry(page, scope.phase == null ? step : scope.phase + "." + step, data, Instant.now()));
        }
    }

    /** Keeps a picture of {@code page}. */
    public static void image(int page, String name, byte[] png) {
        Scope scope = CURRENT.get();
        if (sink == null || scope == null || png == null) return;
        synchronized (scope) {
            scope.images.add(new Image(page, scope.phase == null ? name : scope.phase + "-" + name, png));
        }
    }

    /** Keeps a box to draw on {@code page}'s picture. */
    public static void box(int page, String layer, String label, double left, double top, double width, double height) {
        Scope scope = CURRENT.get();
        if (sink == null || scope == null) return;
        synchronized (scope) {
            scope.boxes.add(new Box(page, layer, scope.phase == null || label == null ? label : scope.phase + ": " + label,
                    left, top, width, height));
        }
    }

    /**
     * Names the part of the job that follows ({@code finalCheck}: the final check reads the finished file with the same
     * reader), so its steps and pictures are told apart from the first reading's; null ends it. Returns the one before.
     */
    public static String phase(String name) {
        Scope scope = CURRENT.get();
        if (sink == null || scope == null) return null;
        synchronized (scope) {
            String before = scope.phase;
            scope.phase = name;
            return before;
        }
    }

    /** {@code work} run on another thread with this thread's scope (the AI adapter's pool). */
    public static <T> Callable<T> carry(Callable<T> work) {
        Scope scope = CURRENT.get();
        if (sink == null || scope == null) return work;
        return () -> {
            Scope before = CURRENT.get();
            CURRENT.set(scope);
            try {
                return work.call();
            } finally {
                if (before == null) CURRENT.remove();
                else CURRENT.set(before);
            }
        };
    }

    /** A small map in order: key, value, key, value, … (null values are left out). */
    public static Map<String, Object> data(Object... keysAndValues) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keysAndValues.length; i += 2) {
            if (keysAndValues[i + 1] != null) m.put(String.valueOf(keysAndValues[i]), keysAndValues[i + 1]);
        }
        return m;
    }

    /** One job's trace on this thread; closing it writes it. */
    public static final class Scope implements AutoCloseable {
        static final Scope NONE = new Scope(null);

        private final Target target;
        private final List<Entry> entries = new ArrayList<>();
        private final List<Image> images = new ArrayList<>();
        private final List<Box> boxes = new ArrayList<>();
        private String phase;

        private Scope(Target target) {
            this.target = target;
        }

        @Override
        public void close() {
            if (target == null) return;
            if (CURRENT.get() == this) CURRENT.remove();
            Sink writer = sink;
            if (writer == null) return;
            List<Entry> e;
            List<Image> i;
            List<Box> b;
            synchronized (this) {
                e = List.copyOf(entries);
                i = List.copyOf(images);
                b = List.copyOf(boxes);
            }
            if (e.isEmpty() && i.isEmpty() && b.isEmpty()) return;
            try {
                writer.write(target, e, i, b);
            } catch (RuntimeException failed) {
                // The trace is for development; it never stops a job.
                org.slf4j.LoggerFactory.getLogger(DebugTrace.class).warn("DEBUG_TRACE_NOT_WRITTEN failureType={}",
                        failed.getClass().getSimpleName());
            }
        }
    }
}
