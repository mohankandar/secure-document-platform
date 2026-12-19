package com.securedoc.platform.application.port.out;

import java.io.InputStream;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The installation's antivirus, asked about every file before it is taken in. Fail closed: a file the antivirus did not
 * answer for is {@link Outcome#NOT_SCANNED}, never clean.
 */
public interface FileScanPort {

    /** Scans one file. Never throws for the scanner's own failure: that is {@link Outcome#NOT_SCANNED}. */
    Verdict scan(InputStream content, long length);

    /** Whether files are scanned at all. */
    default boolean on() {
        return true;
    }

    /** No antivirus is set: files are not scanned. */
    FileScanPort OFF = new FileScanPort() {
        @Override public Verdict scan(InputStream content, long length) {
            throw new IllegalStateException("No antivirus is set");
        }
        @Override public boolean on() {
            return false;
        }
    };

    enum Outcome { CLEAN, INFECTED, NOT_SCANNED }

    /**
     * What the antivirus said. {@code threat} is the antivirus's name for what it found (INFECTED only), cut to a safe
     * form: never content, never the file's name.
     */
    record Verdict(Outcome outcome, String threat) {

        private static final Pattern SAFE_THREAT = Pattern.compile("[A-Za-z0-9._:+-]{1,120}");

        public Verdict {
            Objects.requireNonNull(outcome);
            threat = outcome == Outcome.INFECTED ? safeThreat(threat) : null;
        }

        public static Verdict clean() {
            return new Verdict(Outcome.CLEAN, null);
        }

        public static Verdict infected(String threat) {
            return new Verdict(Outcome.INFECTED, threat);
        }

        public static Verdict notScanned() {
            return new Verdict(Outcome.NOT_SCANNED, null);
        }

        /**
     * The threat name as the antivirus gave it, when it is a plain name; otherwise "unnamed". No slash: a path-shaped
     * name (an ICAP server chooses its own text) would carry the file's name. A colon stays, for names such as
     * {@code HEUR:Trojan.Generic}; without a slash or backslash it cannot make a path.
     */
        static String safeThreat(String threat) {
            String plain = threat == null ? "" : threat.strip();
            return SAFE_THREAT.matcher(plain).matches() ? plain : "unnamed";
        }
    }
}
