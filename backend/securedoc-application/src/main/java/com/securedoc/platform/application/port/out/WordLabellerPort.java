package com.securedoc.platform.application.port.out;

import java.util.List;

/**
 * Task 0259 (TRAINED-LABELLER.md section 7, shadow mode): the trained word labeller. It tags a page's words, each with
 * one tag ({@code O}, {@code B-<KIND>-VALUE}, {@code I-<KIND>-VALUE}, or a label tag) and its probability, in the
 * words' order. Used beside the rules only; nothing it answers changes a finding.
 */
public interface WordLabellerPort {

    /** One word as read: its text and its box as fractions of the page (0 to 1), and its reading confidence (0 to 1). */
    record Word(String text, double left, double top, double width, double height, double confidence) { }

    /** One word's tag and its probability. */
    record Label(String tag, double probability) { }

    /** The labeller's answer: the model's version and one label per word. */
    record Labels(String version, List<Label> labels) {
        public Labels {
            labels = List.copyOf(labels);
        }
    }

    Labels label(List<Word> words) throws Unavailable;

    /** The labeller could not answer; {@code reason} is a code, never text from a page. */
    final class Unavailable extends Exception {
        private final String reason;

        public Unavailable(String reason) {
            super(reason);
            this.reason = reason;
        }

        public String reason() {
            return reason;
        }
    }
}
