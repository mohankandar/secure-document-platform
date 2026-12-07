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

    /**
     * Task 0264: the OCR adapter says a page it was to read another way was read the standard way (its own fallback,
     * logged READING_FALLBACK). Nothing happens outside {@link #tracked}.
     */
    public static void fellBack() {
        boolean[] flag = FELL_BACK.get();
        if (flag != null) flag[0] = true;
    }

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
}
