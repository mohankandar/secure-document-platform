package com.securedoc.platform.api.processing;

/**
 * Task 0345: a stage's workers on this server: the number set (by the capacity, or fixed) and how many of those threads
 * still run.
 */
public record StageWorkCount(int set, int alive) {

    /** Fewer alive than set: a worker died. */
    public boolean workerDied() {
        return alive < set;
    }

    @Override
    public String toString() {
        return alive + "/" + set;
    }
}
