package com.securedoc.platform.application.intake.watched.trigger;

/**
 * Task 0293: reads a customer's trigger file (JSON or XML) through a {@link TriggerFileRule}. A clean seam: platform-core's
 * intake module may take this reading over later; nothing after it changes.
 *
 * <p>Never throws for the file's content: a file it can't use comes back {@link TriggerFileReading#isRefused() refused}
 * with its code. Content over {@link #MAX_BYTES} is refused unread.</p>
 */
public interface TriggerFileReaderPort {

    /** The largest trigger file read (1 MiB). */
    int MAX_BYTES = 1024 * 1024;

    TriggerFileReading read(TriggerFileRule rule, byte[] content);
}
