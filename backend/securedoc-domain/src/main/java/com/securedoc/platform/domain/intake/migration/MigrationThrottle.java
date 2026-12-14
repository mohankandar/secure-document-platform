package com.securedoc.platform.domain.intake.migration;

/**
 * Task 0308 (design step 3): how many contracts of one list are fetched at once. A busy answer (429, 503) or a slow one
 * halves it down to 1; it grows back by one after {@link #QUICK_TO_GROW} quick answers in a row, never above the list's
 * setting. Kept in memory: after a restart a list starts again at its setting.
 */
public final class MigrationThrottle {

    public static final int QUICK_TO_GROW = 20;
    private final int most;
    private int now;
    private int quick;

    public MigrationThrottle(int most) {
        if (most < 1) throw new IllegalArgumentException("most");
        this.most = most;
        this.now = most;
    }

    public synchronized int allowed() { return now; }

    /** A busy or slow answer: half as many at once, at least one. */
    public synchronized void slowDown() {
        now = Math.max(1, now / 2);
        quick = 0;
    }

    /** A quick answer; the 20th in a row allows one more at once. */
    public synchronized void quickAnswer() {
        if (now >= most) {
            quick = 0;
            return;
        }
        if (++quick >= QUICK_TO_GROW) {
            now++;
            quick = 0;
        }
    }
}
