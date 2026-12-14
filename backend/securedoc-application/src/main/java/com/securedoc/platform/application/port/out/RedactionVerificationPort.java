package com.securedoc.platform.application.port.out;

import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.List;

/**
 * Verifies the security properties expected from a finished V1 redaction artifact.
 * Implementations inspect the generated PDF; callers must not export an artifact that
 * fails verification. Native text on untouched pages is allowed, but pages containing
 * redaction targets must satisfy the permanent burn/coverage checks.
 */
public interface RedactionVerificationPort {

    /**
     * Verifies a selective permanent-redaction output against independent source expectations.
     *
     * @param pdfContent generated PDF content stream
     * @param expectedSourcePageCount page count recorded from source extraction, not from the redaction result
     * @param expectedTargets exact normalized regions that should have been permanently covered
     */
    VerificationResult verify(InputStream pdfContent,
                              int expectedSourcePageCount,
                              List<RedactionTarget> expectedTargets);

    /** Test/backward-compatible convenience overload for small in-memory fixtures. */
    default VerificationResult verify(byte[] pdfContent,
                                      int expectedSourcePageCount,
                                      List<RedactionTarget> expectedTargets) {
        return verify(pdfContent == null ? null : new ByteArrayInputStream(pdfContent),
                expectedSourcePageCount, expectedTargets);
    }

    /**
     * Task 0044: the final check with the output options and the values that were redacted. With a searchable text
     * layer, redacted pages may hold (OCR) text; in every mode, no redacted value may appear in the text of any output
     * page (failure {@link TechnicalFailureCode#REDACTION_VALUE_IN_OUTPUT_TEXT}). The comparison is in memory only.
     * An implementation that cannot run that comparison must refuse rather than pass.
     */
    default VerificationResult verify(InputStream pdfContent,
                                      int expectedSourcePageCount,
                                      List<RedactionTarget> expectedTargets,
                                      boolean searchableText,
                                      RedactedValues redactedValues) {
        if (searchableText || (redactedValues != null && !redactedValues.isEmpty())) {
            throw new UnsupportedOperationException("This verifier cannot check the output text for redacted values");
        }
        return verify(pdfContent, expectedSourcePageCount, expectedTargets);
    }

    /**
     * The values that were redacted, for the final check only. Held in memory for one verification and never saved,
     * logged or printed: {@link #toString()} gives the count only and there is no getter for the raw values.
     * Each value is kept in its compared form (letters and digits only, lower case); values shorter than
     * {@link #MIN_CHARACTERS} are left out because they cannot be told apart from other numbers on a page.
     */
    final class RedactedValues {
        public static final int MIN_CHARACTERS = 4;
        private static final RedactedValues NONE = new RedactedValues(List.of());

        private final List<String> compared;
        /** Task 0165: per value, codes only (its kind and the page it was covered on); null: not named. */
        private final List<String> labels;

        private RedactedValues(List<String> compared) {
            this(compared, java.util.Collections.nCopies(compared.size(), (String) null));
        }

        private RedactedValues(List<String> compared, List<String> labels) {
            this.compared = List.copyOf(compared);
            this.labels = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(labels));
        }

        public static RedactedValues none() {
            return NONE;
        }

        /** Raw values as they appear on the page; each becomes its compared form, duplicates and short ones dropped. */
        public static RedactedValues of(java.util.Collection<String> rawValues) {
            java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
            if (rawValues != null) {
                for (String raw : rawValues) {
                    String c = comparable(raw);
                    if (c.length() >= MIN_CHARACTERS) out.add(c);
                }
            }
            return out.isEmpty() ? NONE : new RedactedValues(new java.util.ArrayList<>(out));
        }

        /**
         * Task 0165 (LV-RED-005 names what it found): raw values, each with a label made of codes only (never the value,
         * e.g. "SSN@p1"), which a match reports. Duplicates and short ones dropped as in {@link #of}.
         */
        public static RedactedValues labelled(java.util.Map<String, String> labelByRawValue) {
            java.util.LinkedHashMap<String, String> out = new java.util.LinkedHashMap<>();
            if (labelByRawValue != null) {
                labelByRawValue.forEach((raw, label) -> {
                    String c = comparable(raw);
                    if (c.length() >= MIN_CHARACTERS) out.putIfAbsent(c, label);
                });
            }
            return out.isEmpty() ? NONE : new RedactedValues(new java.util.ArrayList<>(out.keySet()),
                    new java.util.ArrayList<>(out.values()));
        }

        /** Letters and digits only, lower case: "412-55-7531" and "412 55 7531" compare the same. */
        public static String comparable(String raw) {
            if (raw == null) return "";
            StringBuilder b = new StringBuilder(raw.length());
            raw.codePoints().filter(Character::isLetterOrDigit).map(Character::toLowerCase).forEach(b::appendCodePoint);
            return b.toString();
        }

        public boolean isEmpty() {
            return compared.isEmpty();
        }

        public int size() {
            return compared.size();
        }

        /**
         * True when a redacted value appears in this page text: a run of consecutive words, starting at a word, that
         * compares equal to it, or, for values of 8 or more characters, one word that contains it.
         */
        public boolean appearsIn(String pageText) {
            return find(pageText) != null;
        }

        /** Task 0165: how a value was found; codes only. */
        public enum Form { WORD_RUN, INSIDE_WORD }

        /** Task 0165: which value was found and how: its label (codes only, null when not named) and the form. */
        public record Found(String label, Form form) {
        }

        /** The first value that appears in this page text, as {@link #appearsIn} reads it; null: none. */
        public Found find(String pageText) {
            if (compared.isEmpty() || pageText == null || pageText.isBlank()) return null;
            List<String> words = new java.util.ArrayList<>();
            for (String w : pageText.split("\\s+")) {
                String c = comparable(w);
                if (!c.isEmpty()) words.add(c);
            }
            for (int v = 0; v < compared.size(); v++) {
                String value = compared.get(v);
                for (int i = 0; i < words.size(); i++) {
                    StringBuilder run = new StringBuilder();
                    for (int j = i; j < words.size() && run.length() < value.length(); j++) {
                        run.append(words.get(j));
                        if (run.length() == value.length() && run.toString().equals(value)) {
                            return new Found(labels.get(v), Form.WORD_RUN);
                        }
                    }
                    if (value.length() >= 8 && words.get(i).contains(value)) {
                        return new Found(labels.get(v), Form.INSIDE_WORD);
                    }
                }
            }
            return null;
        }

        @Override
        public String toString() {
            return "RedactedValues[count=" + compared.size() + "]";
        }
    }

    /**
     * hasExtractableText means extractable text was found on a page that was required to be
     * burn-flattened because it contains a redaction target. Untouched-page text is permitted.
     *
     * <p>Task 0023 C3: {@code failureCode} names the exact check that failed (a {@code REDACTION_*}
     * code), so the reason reaches the incident and the audit. {@code failureReason} is a fixed,
     * content-free sentence for the same check.
     */
    record VerificationResult(
            boolean safe,
            int pageCount,
            int expectedRedactionCount,
            int coveredRedactionCount,
            boolean hasExtractableText,
            String failureReason,
            TechnicalFailureCode failureCode,
            String found
    ) {
        /** Task 0165: {@code found}, for a value found in the output, says what and where in codes only; else null. */
        public VerificationResult(boolean safe, int pageCount, int expectedRedactionCount, int coveredRedactionCount,
                                  boolean hasExtractableText, String failureReason, TechnicalFailureCode failureCode) {
            this(safe, pageCount, expectedRedactionCount, coveredRedactionCount, hasExtractableText, failureReason,
                    failureCode, null);
        }

        /** Task 0165 (LV-RED-005): a covered value found in the output; {@code found} in codes only. */
        public static VerificationResult valueFound(int pageCount, int expectedCount, int coveredCount, String reason,
                                                    String found) {
            return new VerificationResult(false, pageCount, expectedCount, coveredCount, true, reason,
                    TechnicalFailureCode.REDACTION_VALUE_IN_OUTPUT_TEXT, found);
        }

        public static VerificationResult safe(int pageCount, int expectedCount, int coveredCount) {
            return new VerificationResult(true, pageCount, expectedCount, coveredCount, false, null, null);
        }

        public static VerificationResult failed(int pageCount, int expectedCount, int coveredCount,
                                                boolean hasExtractableText, TechnicalFailureCode code,
                                                String reason) {
            return new VerificationResult(false, pageCount, expectedCount, coveredCount,
                    hasExtractableText, reason, code == null ? TechnicalFailureCode.REDACTION_OUTPUT_UNPARSABLE : code);
        }
    }
}
