package com.securedoc.platform.application.port.out;

import java.util.List;

/**
 * Task 0343a (owner 12 Dec 14:00): under a licence for tests, the mark on a finished copy is stamped last, after every
 * check has read the copy without it, and then checked to have added only the mark. No check ever reads a marked page,
 * so a test result is the production result.
 */
public interface TestMarkPort {

    /**
     * The finished copy with the test mark stamped on every page (kept off its redaction boxes) and the file flag set.
     * The caller closes the returned content.
     */
    ReplayableContent stamp(ReplayableContent finished, List<PdfRedactionPort.RedactionTarget> targets);

    /**
     * Fail closed: whether {@code stamped} is {@code finished} with only the mark added. Never names content.
     */
    Check onlyTheMark(ReplayableContent finished, ReplayableContent stamped);

    /** {@code why} is a short code ({@code STREAM_CHANGED}, {@code TEXT_CHANGED} ...); {@code page} 0 for the file. */
    record Check(boolean onlyTheMark, int page, String why) {
        public static Check passed() {
            return new Check(true, 0, null);
        }

        public static Check failed(int page, String why) {
            return new Check(false, page, why);
        }
    }
}
