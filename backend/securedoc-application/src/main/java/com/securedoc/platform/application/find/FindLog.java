package com.securedoc.platform.application.find;

import com.securedoc.platform.domain.find.FindResult;
import com.securedoc.platform.domain.find.FindResult.Outcome;
import com.securedoc.platform.domain.find.FindResult.Source;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The values Find left visible, and why, while {@link CheckOne} runs: one scope per run on the detecting thread. Only
 * kinds, pages, boxes and reason codes, never a value. Outside a scope every call does nothing, so the readers that
 * record here cost nothing elsewhere (the final check, tests). Recording never throws: a reason that is not a code is
 * recorded as {@link #DROPPED}. Per thread: the finders that record run on the detecting thread today; a finder moved to
 * a pool would record nothing, silently.
 *
 * <p>Scaffolding, not the target: it lets {@link CheckOne} wrap today's detection service unchanged. It goes when each
 * finder returns its own part of the {@link FindResult} directly. Only {@link CheckOne} opens and reads a scope (both
 * package-private here). The finders that record live in other packages, so the three recording calls must stay public;
 * CheckOneTest fails if any other class names this one.
 */
public final class FindLog {

    /** The reason when a reader dropped a value without naming why. */
    public static final String DROPPED = "RULE_DROPPED";

    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,59}");
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();

    private FindLog() {
    }

    /** A run's scope on this thread; closing it stops the recording. */
    static Scope open() {
        Scope scope = new Scope(CURRENT.get());
        CURRENT.set(scope);
        return scope;
    }

    /** A value of {@code kind} seen on {@code page} and left visible for {@code reason} (a code). */
    public static void visible(int page, EntityType kind, BoundingBox box, Source source, String reason) {
        Scope scope = CURRENT.get();
        if (scope == null || kind == null || source == null || page < 1) return;
        String code = reason != null && CODE.matcher(reason).matches() ? reason : DROPPED;
        try {
            scope.seen.add(new FindResult.Seen(page, kind, box, Outcome.VISIBLE, code, source, false));
        } catch (RuntimeException notRecorded) {
            // Never stops a search: a value that can't be recorded is left out of the record only.
        }
    }

    /** Why the reader is about to drop the value it weighs (taken by {@link #takeReason}). */
    public static void dropReason(String reason) {
        Scope scope = CURRENT.get();
        if (scope != null) scope.pending = reason;
    }

    /** The reason given since the last call, else {@code fallback}; the reason is cleared. */
    public static String takeReason(String fallback) {
        Scope scope = CURRENT.get();
        if (scope == null) return fallback;
        String reason = scope.pending;
        scope.pending = null;
        return reason == null ? fallback : reason;
    }

    /** One run's record. */
    static final class Scope implements AutoCloseable {
        private final Scope before;
        private final List<FindResult.Seen> seen = new ArrayList<>();
        private String pending;

        private Scope(Scope before) {
            this.before = before;
        }

        /** The values left visible so far, in the order they were seen. */
        List<FindResult.Seen> seen() {
            return List.copyOf(seen);
        }

        @Override
        public void close() {
            if (CURRENT.get() != this) return;
            if (before == null) CURRENT.remove();
            else CURRENT.set(before);
        }
    }
}
