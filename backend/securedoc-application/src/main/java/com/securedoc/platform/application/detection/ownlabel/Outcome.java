package com.securedoc.platform.application.detection.ownlabel;

/**
 * Task 0162 (owner decision D1): what happens to a candidate. COVER: covered without a person. PERSON: a person
 * decides, with {@code reason} and the {@code labelWords} that make the sentence on the Review screen. DROP: no finding,
 * with its {@code dropReason} (task 0368: every drop names one).
 */
public record Outcome(Decision decision, ReasonCode reason, String labelWords, DropReason dropReason) {

    public enum Decision { COVER, PERSON, DROP }

    public Outcome {
        if (decision == null) throw new IllegalArgumentException("Decision must not be null");
        if (decision == Decision.PERSON && reason == null) {
            throw new IllegalArgumentException("A finding for a person needs its reason code");
        }
        if (decision != Decision.PERSON) reason = null;
        if (decision == Decision.DROP) labelWords = null;
        if (decision == Decision.DROP && dropReason == null) {
            throw new IllegalArgumentException("A drop needs its reason (task 0368)");
        }
        if (decision != Decision.DROP) dropReason = null;
    }

    /** A cover or a finding for a person (a drop needs its reason: {@link #drop(DropReason)}). */
    public Outcome(Decision decision, ReasonCode reason, String labelWords) {
        this(decision, reason, labelWords, null);
    }

    public static Outcome cover(String labelWords) {
        return new Outcome(Decision.COVER, null, labelWords);
    }

    public static Outcome person(ReasonCode reason, String labelWords) {
        return new Outcome(Decision.PERSON, reason, labelWords);
    }

    public static Outcome drop(DropReason why) {
        return new Outcome(Decision.DROP, null, null, why);
    }

    public boolean covers() {
        return decision == Decision.COVER;
    }

    public boolean forAPerson() {
        return decision == Decision.PERSON;
    }

    public boolean dropped() {
        return decision == Decision.DROP;
    }
}
