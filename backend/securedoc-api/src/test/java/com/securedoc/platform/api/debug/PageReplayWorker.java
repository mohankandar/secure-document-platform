package com.securedoc.platform.api.debug;

/**
 * Runs the page replay outside the test runner, so several replays of one build can run side by side, each in its own
 * JVM on the classes that one build compiled. It reads the same settings as the replay ({@code REPLAY_LIST},
 * {@code REPLAY_OUT}, {@code REPLAY_CASE} and the switches) and prints the same lines.
 *
 * <p>Exit 0: every file of the list replayed (a file the redacted copy's safety check stops counts as replayed, as in
 * the test). Exit 1: a file failed or the replay could not start, so a gate never reads a partial share as a whole one.</p>
 */
final class PageReplayWorker {

    private PageReplayWorker() {
    }

    public static void main(String[] args) {
        int exit = 0;
        try {
            new PageReplayTool().replay();
            if (!System.getenv().getOrDefault("REPLAY_SAVED_READINGS", "").isBlank()) {
                System.out.println("REPLAY_SAVED_READINGS " + SavedReadingsOcr.counts());
            }
        } catch (Throwable e) {
            System.out.println("REPLAY_WORKER_FAILED " + e);
            exit = 1;
        }
        System.out.flush();
        System.exit(exit);
    }
}
