package com.securedoc.platform.application.port.out;

import java.util.List;

/**
 * Outbound port for deterministic/rule-based sensitive-data recognition and validation.
 * This port runs in parallel with the AI-first {@link SensitiveContentAnalysisPort}; it is
 * supporting evidence and must not gate semantic AI discovery.
 *
 * <p>The application layer depends only on this interface — never on regex implementation details.
 */
public interface SensitiveDataDetectionPort {

    /**
     * Task 0162 (E4): the detector name of a labelled SSN last four ("SSN ending in 1234", "XXX-XX-1234"). The caller
     * keeps such a finding only when the entity treats labelled last fours as sensitive.
     */
    String SSN_LAST_FOUR_DETECTOR = "own-label-rule-last-four";

    /**
     * Task 0169: the detector name of a value read from a passport's MRZ line 2. The line is printed in a fixed-width
     * font, so the box is the value's share of the line ({@code FindingLocationMapper.resolveMrzBox}), not the OCR word.
     */
    String MRZ_DETECTOR = "own-label-rule-mrz";

    /**
     * Task 0179: the detector name of an MRZ date of birth on a line not read as 44 characters, which the printed date of
     * birth under its own label confirms. Its box is the date's share of the one OCR word holding it
     * ({@code FindingLocationMapper.resolveMrzWordBox}), never the whole word (the passport number is in it too).
     */
    String MRZ_WORD_DETECTOR = "own-label-rule-mrz-word";

    /**
     * The detector name of a card whose last group the reading glued on by a dot and cut short, decided under its own
     * label (card-cut-tail). Its box reaches the characters the reading missed ({@code FindingLocationMapper.resolveCutTailBox}).
     */
    String CARD_CUT_TAIL_DETECTOR = "own-label-rule-card-cut-tail";

    /**
     * Task 0298: the detector name of another copy of a value already found (same characters, whole words, same
     * pages searched; {@code SameValueCopies}). Its proof is the equality: it takes its value's kind and decision.
     */
    String SAME_VALUE_DETECTOR = "same-value";

    /**
     * Task 0380: the detector name of a near copy of a proven card on its page (same digit count, exactly one digit
     * different; {@code NearCardCopies}). It takes the card's kind and label words: one wrong digit is that card misread.
     */
    String NEAR_CARD_COPY_DETECTOR = "near-card-copy";

    /**
     * Task 0291: the detector name of a value of a machine-readable zone whose check digits all pass
     * ({@code MrzZone}; TD1, TD2 or TD3). The zone's lines were read exactly as printed, so the box is the value's share
     * of its line by that line's own count (30, 36 or 44; {@code FindingLocationMapper.resolveMrzBox}).
     */
    String MRZ_ZONE_DETECTOR = "own-label-rule-mrz-zone";

    /** Task 0169: the characters of a passport's MRZ line (TD3). */
    int MRZ_LINE_CHARACTERS = 44;

    /**
     * Task 0179: the first characters of an MRZ line 2 the reader takes only as printed (number, check digits,
     * nationality, date of birth, sex, expiry); OCR's extra or missing characters are in the rest.
     */
    int MRZ_FIXED_CHARACTERS = 28;

    /**
     * Detects sensitive data in the given text pages.
     *
     * @param pages the extracted text pages to scan
     * @return detection results with per-finding metadata (never raw matched values)
     */
    DetectionOutput detect(List<PageInput> pages);

    /**
     * Input representing a single page of extracted text.
     */
    record PageInput(int pageNumber, String text, List<TextExtractionPort.TextSpan> spans) {
        public PageInput {
            if (pageNumber < 1) {
                throw new IllegalArgumentException("Page number must be >= 1");
            }
            if (text == null) {
                text = "";
            }
            spans = spans == null ? List.of() : List.copyOf(spans);
        }

        /** Text only: labels are found by text lines (task 0162). */
        public PageInput(int pageNumber, String text) {
            this(pageNumber, text, List.of());
        }

        /** Page number and length only: page text holds the values being redacted (task 0015). */
        @Override
        public String toString() {
            return "PageInput[pageNumber=" + pageNumber + ", characters=" + text.length() + "]";
        }
    }

    /**
     * Output of the detection process.
     */
    record DetectionOutput(List<DetectedEntity> entities) {
        public DetectionOutput {
            if (entities == null) {
                entities = List.of();
            } else {
                entities = List.copyOf(entities);
            }
        }

        public int totalCount() {
            return entities.size();
        }

        public boolean hasFindings() {
            return !entities.isEmpty();
        }
    }

    /**
     * A single detected sensitive entity.
     * Contains safe metadata only: type, page, offsets, confidence and detector. It never carries
     * the found value, in full, masked or in part (task 0015).
     *
     * <p>Task 0162: {@code reasonCode} (an {@code OwnLabelRule} reason, for a finding a person decides) and
     * {@code labelWords} (the label phrase as printed, never the value) are null when the reader gives none.</p>
     */
    record DetectedEntity(
            String entityType,
            int pageNumber,
            int startOffset,
            int endOffset,
            double confidence,
            String detectorName,
            String detectorVersion,
            String reasonCode,
            String labelWords
    ) {
        public DetectedEntity(String entityType, int pageNumber, int startOffset, int endOffset, double confidence,
                              String detectorName, String detectorVersion) {
            this(entityType, pageNumber, startOffset, endOffset, confidence, detectorName, detectorVersion, null, null);
        }

        public DetectedEntity {
            if (entityType == null || entityType.isBlank()) {
                throw new IllegalArgumentException("EntityType must not be blank");
            }
            if (pageNumber < 1) {
                throw new IllegalArgumentException("Page number must be >= 1");
            }
            if (confidence < 0.0 || confidence > 1.0) {
                throw new IllegalArgumentException("Confidence must be between 0.0 and 1.0");
            }
        }
    }
}

