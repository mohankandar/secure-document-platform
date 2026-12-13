package com.securedoc.platform.application.settings.engine;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Task 0351 step 4: the AI models of the case whose job runs on this thread, as {@link
 * com.securedoc.platform.application.reading.ReadingScope} carries the reading. The staged worker sets it around each job
 * from the case's engine profile; the AI connectors ask {@link #current()} when a request starts (on the job's thread,
 * before any pool of their own). Outside a job (warm-up, a person's action): {@link Models#INSTALL}, the install's models.
 */
public final class CaseModelScope {

    /** The text and picture model names; empty: the install's model. */
    public record Models(String text, String picture) {
        public static final Models INSTALL = new Models("", "");

        public Models {
            text = text == null ? "" : text.strip();
            picture = picture == null ? "" : picture.strip();
        }
    }

    private static final ThreadLocal<Models> CURRENT = new ThreadLocal<>();

    private CaseModelScope() {
    }

    /** The models for this thread: the install's unless a job set the case's. */
    public static Models current() {
        Models m = CURRENT.get();
        return m == null ? Models.INSTALL : m;
    }

    /** Runs {@code work} with {@code models} as this thread's models, then puts back what was there. */
    public static <T> T using(Models models, Supplier<T> work) {
        Objects.requireNonNull(models, "models must not be null");
        Models previous = CURRENT.get();
        CURRENT.set(models);
        try {
            return work.get();
        } finally {
            if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
        }
    }
}
