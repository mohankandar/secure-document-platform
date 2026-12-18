package com.securedoc.platform.application.reading;


import java.util.Objects;
import java.util.function.Supplier;

/**
 * Task 0218: which reading the OCR on this thread uses. The staged worker sets the platform's reading
 * ({@code securedoc.reading.engine}) for the steps that read pages to find values (Text, Find, Vision); everywhere else,
 * and in the burn check and the final check whatever the step, it is {@link ReadingEngine#STANDARD}. The OCR adapter
 * asks {@link #current()}.
 */
public final class ReadingScope {
    private static final ThreadLocal<ReadingEngine> CURRENT = new ThreadLocal<>();

    private ReadingScope() {
    }

    /** The reading for this thread: standard unless a scope chose another. */
    public static ReadingEngine current() {
        ReadingEngine engine = CURRENT.get();
        return engine == null ? ReadingEngine.STANDARD : engine;
    }

    /** Runs {@code work} with {@code engine} as this thread's reading, then puts back what was there. */
    public static <T> T using(ReadingEngine engine, Supplier<T> work) {
        Objects.requireNonNull(engine, "engine must not be null");
        ReadingEngine previous = CURRENT.get();
        CURRENT.set(engine);
        try {
            return work.get();
        } finally {
            if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
        }
    }

    private static final ThreadLocal<boolean[]> FELL_BACK = new ThreadLocal<>();

    /** Task 0264: what {@link #tracked} returns: the work's result and whether any page fell back to the standard reading. */
    public record Tracked<T>(T result, boolean fellBack) { }

    /** Task 0264: as {@link #using}, and says whether any page of {@code work} fell back to the standard reading. */
    public static <T> Tracked<T> tracked(ReadingEngine engine, Supplier<T> work) {
        boolean[] previous = FELL_BACK.get();
        boolean[] flag = {false};
        FELL_BACK.set(flag);
        try {
            T result = using(engine, work);
            return new Tracked<>(result, flag[0]);
        } finally {
            if (previous == null) FELL_BACK.remove(); else FELL_BACK.set(previous);
            if (previous != null && flag[0]) previous[0] = true;
        }
    }

    /** Runs {@code work} with the standard reading: the burn check and the final check (the safety net). */
    public static <T> T standard(Supplier<T> work) {
        return using(ReadingEngine.STANDARD, work);
    }

    /**
     * Task 0263 part 2 (owner 18:43, internal only): how one step's page readings were read. Counted only for the reading
     * the step chose ({@link #counting}); a standard reading nested in it (a safety-net re-read) is not counted.
     *
     * @param python   pages the reading service read
     * @param standard pages read the standard way because the step's reading is standard
     * @param fallback pages read the standard way because the reading service did not read them
     */
    public record Tally(int python, int standard, int fallback) {
        public static final Tally NONE = new Tally(0, 0, 0);

        public boolean none() {
            return python == 0 && standard == 0 && fallback == 0;
        }

        /** PYTHON, STANDARD or MIXED (read both ways); empty when nothing was counted. */
        public String reading() {
            boolean py = python > 0, std = standard + fallback > 0;
            return py && std ? "MIXED" : py ? "PYTHON" : std ? "STANDARD" : "";
        }
    }

    private static final class Counter {
        final ReadingEngine engine;
        int python, standard, fallback;

        Counter(ReadingEngine engine) {
            this.engine = engine;
        }
    }

    private static final ThreadLocal<Counter> COUNTER = new ThreadLocal<>();

    /**
     * Runs {@code work} with {@code engine} as this thread's reading and counts its page readings; {@code counted}
     * gets the tally, also when the work fails.
     */
    public static <T> T counting(ReadingEngine engine, Supplier<T> work, java.util.function.Consumer<Tally> counted) {
        Counter previous = COUNTER.get();
        Counter counter = new Counter(Objects.requireNonNull(engine, "engine must not be null"));
        COUNTER.set(counter);
        try {
            return using(engine, work);
        } finally {
            if (previous == null) COUNTER.remove(); else COUNTER.set(previous);
            counted.accept(new Tally(counter.python, counter.standard, counter.fallback));
        }
    }

    /** The OCR adapter: the reading service read a page. */
    public static void readByService() {
        Counter c = COUNTER.get();
        if (c != null && c.engine == ReadingEngine.PYTHON && current() == ReadingEngine.PYTHON) c.python++;
    }

    /**
     * A page meant for the reading service was read the standard way instead. Counted for the document (task 0263 part 2),
     * and marked for {@link #tracked} (task 0264); outside both nothing happens. Since task 0270 the OCR adapter never
     * does this (a page the service does not read is not read), so nothing calls it there; kept for the counts' meaning.
     */
    public static void fellBack() {
        boolean[] flag = FELL_BACK.get();
        if (flag != null) flag[0] = true;
        Counter c = COUNTER.get();
        if (c != null && c.engine == ReadingEngine.PYTHON && current() == ReadingEngine.PYTHON) c.fallback++;
    }

    /** The OCR adapter: a page was read the standard way because this thread's reading is standard. */
    public static void readStandard() {
        Counter c = COUNTER.get();
        if (c != null && c.engine == ReadingEngine.STANDARD && current() == ReadingEngine.STANDARD) c.standard++;
    }

    /** The engine that read a page and its version, as the reader reported them. */
    public record Reported(String engine, String version) { }

    private static final ThreadLocal<java.util.Map<Integer, Reported>> REPORTED = new ThreadLocal<>();

    /** The OCR adapter: the engine that read {@code page} on this thread, as the reader reported it. */
    public static void reported(int page, String engine, String version) {
        java.util.Map<Integer, Reported> byPage = REPORTED.get();
        if (byPage == null) {
            byPage = new java.util.HashMap<>();
            REPORTED.set(byPage);
        }
        byPage.put(page, new Reported(engine, version));
    }

    /** The engine that read {@code page} on this thread since {@link #forget}; null when OCR did not read it. */
    public static Reported reportedFor(int page) {
        java.util.Map<Integer, Reported> byPage = REPORTED.get();
        return byPage == null ? null : byPage.get(page);
    }

    /** Forgets every engine reported on this thread (before pages are read). */
    public static void forget() {
        REPORTED.remove();
    }
}
