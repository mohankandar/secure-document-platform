package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegion;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fail-safe for structured sensitive fields recovered from OCR.
 *
 * <p>This is intentionally scoped to OCR pages and to strong field-label syntax. It does not
 * replace AI or deterministic discovery. Instead it protects the V1 workflow from a silent miss
 * when OCR clearly recovered a sensitive field label but the downstream detector did not create
 * a usable finding. A confidently recognized credit-score value is converted into a normal
 * located finding so it can be auto-redacted. A non-empty but unresolved field becomes an
 * unlocated review signal so the package cannot silently export.</p>
 *
 * <p>Important: OCR engines do not guarantee logical text order. On forms they may emit labels
 * in one block and values in another block even when the words occupy the same visual row. The
 * credit-score guard therefore has a geometry-based fallback using OCR spans in addition to the
 * normalized text-line path.</p>
 */
final class OcrSensitiveFieldSafetyPolicy {

    private static final String DETECTOR_NAME = "ocr-sensitive-field-guard";
    private static final String DETECTOR_VERSION = "1.6.0";
    private static final double LOCATED_SCORE_CONFIDENCE = 0.94;
    private static final double REVIEW_SIGNAL_CONFIDENCE = 0.50;

    // Requiring an explicit field delimiter avoids turning privacy prose such as "Social Security number and income"
    // into a review item. A run of marks is one delimiter: in "SSN#: 123-45-6789" the value starts after both marks, so a
    // covered value is seen as covered rather than read as ": ..." and sent to a person.
    private static final Pattern FIELD_LINE = Pattern.compile(
            "(?im)^[ \\t]*(social[ \\t]+security(?:[ \\t]+number)?|ssn|date[ \\t]+of[ \\t]+birth|dob|"
                    + "credit[ \\t]+card(?:[ \\t]+number)?|card[ \\t]+number|credit[ \\t]+score)"
                    + "[ \\t]*([:#-](?:[ \\t]*[:#-])*)[ \\t]*(.*?)[ \\t]*$");


    /** A field's label alone on its line, with no delimiter: a caption over its value ("Date of Birth" over a box). */
    private static final Pattern CAPTION_LINE = Pattern.compile(
            "(?im)^[ \\t]*(social[ \\t]+security(?:[ \\t]+number)?|ssn|date[ \\t]+of[ \\t]+birth|dob|"
                    + "credit[ \\t]+card(?:[ \\t]+number)?|card[ \\t]+number|credit[ \\t]+score)[ \\t]*$");

    /**
     * A caption whose value no reader read goes to a person ({@code securedoc.detection.caption-value-not-read.enabled},
     * default off; set at start, tests set and reset it).
     */
    private static volatile boolean captionValueNotRead =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.CAPTION_VALUE_NOT_READ_DEFAULT);

    static void captionValueNotRead(boolean on) {
        captionValueNotRead = on;
    }

    private static final Pattern EXACT_CREDIT_SCORE = Pattern.compile("^(\\d{3})$");
    private static final Pattern MASKED_CARD = Pattern.compile(
            "(?i)^(?=.*[x*])(?:[x*0-9][ -]?){4,25}$");
    private static final Pattern SAFE_EMPTY_VALUE = Pattern.compile(
            "(?i)^(?:n/?a|none|not\\s+applicable|blank|unknown|not\\s+provided|redacted|masked)?$");
    private static final Pattern MASK_GRAPHIC_TEXT = Pattern.compile(
            "^[\\s|_\\-\u2013\u2014\u2580-\u259f]+$");

    // Geometry fallback thresholds. Normal prose word spacing is much tighter than a form's
    // label/value gap. The minimum gap keeps "credit score and payment history" from looking like
    // a field. The maximum gap prevents binding a label to an unrelated value across the page.
    private static final double MAX_FIELD_VALUE_GAP = 0.60;
    private static final double SAME_ROW_CENTER_TOLERANCE = 0.018;
    private static final double VALUE_ROW_CENTER_TOLERANCE = 0.030;

    Evaluation evaluate(Map<Integer, PageText> pagesByNumber,
                        List<DetectedEntity> existingEntities,
                        Set<EntityType> enabledTypes) {
        List<DetectedEntity> located = new ArrayList<>();
        Set<ReviewSignal> reviewSignals = new LinkedHashSet<>();
        int strongLabelCount = 0;
        int spatialScoreCandidateCount = 0;
        int blankFields = 0;

        for (PageText page : pagesByNumber.values()) {
            if (page.source() != ExtractionSource.OCR || page.text().isBlank()) {
                continue;
            }

            // Task 0131: a value bound to its own label on its row (any separator or none, table cells, a card's
            // label column, the ID-card layout) is a located finding with the label evidence typed text has.
            for (DetectedEntity bound : OcrLabelBinding.find(page, enabledTypes, today())) {
                if (!hasNewCoverage(located, parseType(bound.entityType()), page.pageNumber(), bound.startOffset(),
                        bound.endOffset())) {
                    located.add(bound);
                }
            }

            Set<EntityType> unresolvedBlankLabels = new LinkedHashSet<>();
            // Task 0105: where each unresolved label stands, so its field area can be covered.
            java.util.Map<EntityType, int[]> labelPlaces = new java.util.EnumMap<>(EntityType.class);

            // First use the normalized textual representation. This remains the preferred path
            // for ordinary OCR forms where label and value were reconstructed onto one line.
            Matcher matcher = FIELD_LINE.matcher(page.text());
            while (matcher.find()) {
                EntityType type = fieldType(matcher.group(1));
                if (type == null || !enabledTypes.contains(type)) {
                    continue;
                }
                strongLabelCount++;

                String rawValue = matcher.group(3) == null ? "" : matcher.group(3).trim();
                if (rawValue.isBlank()) {
                    // A source document may already contain a permanent blackout. OCR then recovers
                    // the strong label but no value characters at all. Trusted visual evidence from
                    // the rendered page can prove that the expected value region is a solid dark
                    // rectangle; in that case there is no exposed value left for a reviewer to find.
                    if (hasVerifiedVisualMaskBesideLabel(
                            page, matcher.start(1), matcher.end(1), type)) {
                        continue;
                    }

                    // OCR may also separate a genuinely exposed value onto another logical line. A
                    // strong sensitive field label with no resolved value and no verified blackout is
                    // therefore still unresolved, not safe. Defer the score decision until geometry
                    // fallback has a chance to recover it; otherwise create a review signal below.
                    if (!hasTypeOnPage(existingEntities, located, type, page.pageNumber())) {
                        unresolvedBlankLabels.add(type);
                        labelPlaces.putIfAbsent(type, new int[] {matcher.start(1), matcher.end(1)});
                    }
                    continue;
                }
                if (SAFE_EMPTY_VALUE.matcher(rawValue).matches()) {
                    continue;
                }

                int valueStart = matcher.start(3);
                // Task 0131 (D8): the value is the first words after the label, not the rest of the row.
                int valueEnd = valueStart + valueLength(rawValue);
                if (isAlreadyMaskedOcrArtifact(page, rawValue, valueStart, valueEnd, type)) {
                    // A pre-masked/redacted source value is already safe. OCR commonly renders a
                    // solid black rectangle as '|', '_' or a very low-confidence short token.
                    // Treating that graphic noise as an unresolved sensitive value creates an
                    // impossible Manual Review task even though no exposed value remains.
                    unresolvedBlankLabels.remove(type);
                    continue;
                }

                if (type == EntityType.CREDIT_SCORE) {
                    DetectedEntity scoreEntity = exactScoreEntity(page.pageNumber(), rawValue, valueStart);
                    if (scoreEntity != null) {
                        // Do not suppress the guard merely because another detector already reported
                        // the same score. mergeEvidence() will deduplicate it and independent guard
                        // evidence can raise an otherwise-low-confidence OCR score above the automatic
                        // redaction threshold. This was a hole in R7.
                        if (!hasNewCoverage(located, EntityType.CREDIT_SCORE,
                                page.pageNumber(), scoreEntity.startOffset(), scoreEntity.endOffset())) {
                            located.add(scoreEntity);
                        }
                        unresolvedBlankLabels.remove(EntityType.CREDIT_SCORE);
                        continue;
                    }
                }

                if (hasExistingCoverage(existingEntities, located, type,
                        page.pageNumber(), valueStart, valueEnd)) {
                    continue;
                }

                // Known, already-safe representations should not create review noise. These checks
                // are only exemptions; actual discovery remains owned by the AI/deterministic path.
                if (type == EntityType.CREDIT_CARD_NUMBER && MASKED_CARD.matcher(rawValue).matches()) {
                    continue;
                }

                // Any explicit non-empty sensitive field that is not safely resolved must pause.
                reviewSignals.add(new ReviewSignal(type, page.pageNumber(), REVIEW_SIGNAL_CONFIDENCE, valueStart, valueEnd,
                        matcher.start(1), matcher.end(1)));
            }

            // A caption (the label alone on its line) with no word read beside it or under it: the value is there but no
            // reader read it (fax noise over it). A person checks the place under the caption; ink is not asked, as the
            // ink check takes line noise for form rules.
            if (captionValueNotRead) {
                Matcher caption = CAPTION_LINE.matcher(page.text());
                while (caption.find()) {
                    EntityType type = fieldType(caption.group(1));
                    if (type == null || !enabledTypes.contains(type)
                            || hasTypeOnPage(existingEntities, located, type, page.pageNumber())) {
                        continue;
                    }
                    FindingLocation.BoundingBox under = valueNotRead(page, caption.start(1), caption.end(1));
                    if (under == null) continue;
                    reviewSignals.add(new ReviewSignal(type, page.pageNumber(), REVIEW_SIGNAL_CONFIDENCE, -1, -1,
                            caption.start(1), caption.end(1), under));
                }
            }

            // Second, resolve a credit-score field from OCR geometry. This intentionally does not
            // depend on newline placement, block ordering, or whether Tesseract preserved the colon.
            if (enabledTypes.contains(EntityType.CREDIT_SCORE)) {
                SpatialScoreResult spatial = resolveSpatialCreditScore(page);
                if (spatial.strongLabelSeen()) {
                    strongLabelCount++;
                }
                if (spatial.candidateSeen()) {
                    spatialScoreCandidateCount++;
                }
                if (spatial.locatedEntity() != null) {
                    DetectedEntity scoreEntity = spatial.locatedEntity();
                    if (!hasNewCoverage(located, EntityType.CREDIT_SCORE,
                            page.pageNumber(), scoreEntity.startOffset(), scoreEntity.endOffset())) {
                        located.add(scoreEntity);
                    }
                    unresolvedBlankLabels.remove(EntityType.CREDIT_SCORE);
                } else if (spatial.requiresReview()) {
                    // Task 0131 (D8): at the unsure value's own place, so its box covers the value, not the row.
                    reviewSignals.add(new ReviewSignal(EntityType.CREDIT_SCORE, page.pageNumber(),
                            REVIEW_SIGNAL_CONFIDENCE, spatial.valueStart(), spatial.valueEnd(), -1, -1));
                    unresolvedBlankLabels.remove(EntityType.CREDIT_SCORE);
                }
            }

            // Final fail-safe: a strong OCR field label must never silently disappear. If its
            // value was blank in logical OCR text and no detector/geometry fallback resolved that
            // entity type anywhere on this page, force Manual Review instead of allowing export.
            for (EntityType unresolvedType : unresolvedBlankLabels) {
                if (!hasTypeOnPage(existingEntities, located, unresolvedType, page.pageNumber())) {
                    int[] label = labelPlaces.getOrDefault(unresolvedType, new int[] {-1, -1});
                    // E6: a truly blank field raises nothing; marks no reader could read go to a person.
                    FieldState field = blankField(page, label[0], label[1]);
                    if (field.field() == Field.BLANK) {
                        blankFields++;
                        continue;
                    }
                    reviewSignals.add(new ReviewSignal(unresolvedType, page.pageNumber(), REVIEW_SIGNAL_CONFIDENCE,
                            -1, -1, label[0], label[1], field.box()));
                }
            }
        }

        return new Evaluation(located, List.copyOf(reviewSignals), strongLabelCount, spatialScoreCandidateCount,
                blankFields);
    }

    private DetectedEntity exactScoreEntity(int pageNumber, String rawValue, int valueStart) {
        Matcher score = EXACT_CREDIT_SCORE.matcher(rawValue);
        if (!score.matches()) {
            return null;
        }
        int numeric = Integer.parseInt(score.group(1));
        if (numeric < 300 || numeric > 850) {
            return null;
        }
        int scoreStart = valueStart + score.start(1);
        int scoreEnd = valueStart + score.end(1);
        return new DetectedEntity(
                EntityType.CREDIT_SCORE.name(), pageNumber,
                scoreStart, scoreEnd, LOCATED_SCORE_CONFIDENCE,
                DETECTOR_NAME, DETECTOR_VERSION);
    }

    /**
     * Finds a visual "Credit Score" label and the nearest OCR token to its right on the same row.
     * This survives Tesseract output such as labels-first/values-second block ordering because the
     * OCR spans retain the real page coordinates and offsets into the normalized text.
     */
    private SpatialScoreResult resolveSpatialCreditScore(PageText page) {
        if (page.spans().isEmpty()) {
            return SpatialScoreResult.none();
        }

        List<OcrToken> tokens = page.spans().stream()
                .map(span -> token(page.text(), span))
                .filter(java.util.Objects::nonNull)
                .sorted(Comparator
                        .comparingDouble(OcrToken::verticalCenter)
                        .thenComparingDouble(OcrToken::left))
                .toList();

        boolean strongLabelSeen = false;
        boolean candidateSeen = false;
        boolean unresolvedCandidate = false;
        int unsureStart = -1;
        int unsureEnd = -1;

        for (int i = 0; i < tokens.size() - 1; i++) {
            OcrToken credit = tokens.get(i);
            if (!"credit".equals(credit.normalized())) {
                continue;
            }

            OcrToken score = findScoreTokenSameRow(tokens, i + 1, credit);
            if (score == null) {
                continue;
            }
            strongLabelSeen = true;

            OcrToken candidate = nearestValueTokenToRight(tokens, score);
            if (candidate == null) {
                continue;
            }
            candidateSeen = true;

            Matcher exact = EXACT_CREDIT_SCORE.matcher(candidate.normalizedNumeric());
            if (exact.matches()) {
                int numeric = Integer.parseInt(exact.group(1));
                if (numeric >= 300 && numeric <= 850) {
                    // Candidate token may include harmless punctuation. Resolve the digit offsets
                    // inside the original OCR token so redaction targets only the value glyphs.
                    String original = candidate.raw();
                    Matcher digits = Pattern.compile("\\d{3}").matcher(original);
                    if (digits.find()) {
                        return new SpatialScoreResult(
                                new DetectedEntity(
                                        EntityType.CREDIT_SCORE.name(), page.pageNumber(),
                                        candidate.startOffset() + digits.start(),
                                        candidate.startOffset() + digits.end(),
                                        LOCATED_SCORE_CONFIDENCE,
                                        DETECTOR_NAME, DETECTOR_VERSION),
                                true, true, false, -1, -1);
                    }
                }
            }

            // Only a value-shaped OCR token should become a fail-safe review item. A bare
            // "credit score" phrase in prose/title text frequently has an ordinary word to its
            // right ("and", "appears", "or", "fields", etc.). Those are category mentions,
            // not unresolved customer values. Keep review fail-safe behavior for score-shaped
            // OCR ambiguity such as 76B / 7B8 / an out-of-range 3-digit token.
            if (looksLikeAmbiguousCreditScoreValue(candidate)) {
                unresolvedCandidate = true;
                if (unsureStart < 0) {
                    unsureStart = candidate.startOffset();
                    unsureEnd = candidate.endOffset();
                }
            }
        }

        return new SpatialScoreResult(null, strongLabelSeen, candidateSeen, unresolvedCandidate, unsureStart,
                unsureEnd);
    }

    private boolean looksLikeAmbiguousCreditScoreValue(OcrToken candidate) {
        String compact = candidate.raw().replaceAll("[^A-Za-z0-9]", "");
        if (compact.length() != 3) {
            return false;
        }
        long digitCount = compact.chars().filter(Character::isDigit).count();
        return digitCount >= 2;
    }


    private boolean hasVerifiedVisualMaskBesideLabel(PageText page,
                                                     int labelStart,
                                                     int labelEnd,
                                                     EntityType type) {
        if (page.visualRegions().isEmpty() || page.spans().isEmpty()) {
            return false;
        }

        List<TextSpan> labelSpans = page.spans().stream()
                .filter(span -> span.startOffset() < labelEnd && labelStart < span.endOffset())
                .toList();
        if (labelSpans.isEmpty()) {
            return false;
        }

        double labelRight = labelSpans.stream()
                .mapToDouble(span -> span.left() + span.width())
                .max()
                .orElse(0.0);
        double labelTop = labelSpans.stream().mapToDouble(TextSpan::top).min().orElse(0.0);
        double labelBottom = labelSpans.stream()
                .mapToDouble(span -> span.top() + span.height())
                .max()
                .orElse(labelTop);
        double labelHeight = Math.max(0.0001, labelBottom - labelTop);
        double labelCenter = labelTop + (labelHeight / 2.0);

        double minimumWidth = switch (type) {
            case CREDIT_CARD_NUMBER -> 0.045;
            case SSN, DATE_OF_BIRTH -> 0.030;
            case CREDIT_SCORE -> 0.018;
            default -> 0.030;
        };

        for (VisualRegion region : page.visualRegions()) {
            if (region.type() != VisualRegionType.SOLID_DARK_RECTANGLE
                    || region.confidence() < 0.90
                    || region.width() < minimumWidth
                    || region.height() < 0.005
                    || region.height() > 0.045
                    || region.width() / region.height() < 1.40) {
                continue;
            }

            double regionRight = region.left() + region.width();
            double horizontalGap = region.left() - labelRight;
            if (regionRight <= labelRight || horizontalGap < -0.005 || horizontalGap > 0.25) {
                continue;
            }

            double regionCenter = region.top() + (region.height() / 2.0);
            double centerGap = Math.abs(regionCenter - labelCenter);
            double verticalTolerance = Math.max(
                    0.020, 1.75 * Math.max(labelHeight, region.height()));
            if (centerGap <= verticalTolerance) {
                return true;
            }
        }
        return false;
    }

    private boolean isAlreadyMaskedOcrArtifact(PageText page,
                                               String rawValue,
                                               int valueStart,
                                               int valueEnd,
                                               EntityType type) {
        String trimmed = rawValue == null ? "" : rawValue.trim();
        if (trimmed.isBlank()) {
            return false;
        }

        List<TextSpan> overlapping = page.spans().stream()
                .filter(span -> span.startOffset() < valueEnd && valueStart < span.endOffset())
                .toList();
        if (overlapping.isEmpty()) {
            // Text alone is not enough to call a field pre-masked. If OCR recovered a strong
            // label but provided no positional evidence for the apparent value, keep the existing
            // fail-safe review behavior.
            return false;
        }

        double averageConfidence = overlapping.stream()
                .mapToDouble(TextSpan::confidence)
                .average()
                .orElse(1.0);
        double tallestSpan = overlapping.stream()
                .mapToDouble(TextSpan::height)
                .max()
                .orElse(0.0);
        double widestSpan = overlapping.stream()
                .mapToDouble(TextSpan::width)
                .max()
                .orElse(0.0);
        double medianPageSpanHeight = medianSpanHeight(page.spans());

        if (MASK_GRAPHIC_TEXT.matcher(trimmed).matches()) {
            // Solid redaction rectangles frequently OCR as one or more vertical bars. Require
            // geometry that looks materially taller than ordinary text plus weak OCR confidence;
            // this avoids treating a normal visible digit/character OCR failure as already safe.
            double maskHeightFloor = Math.max(0.014, medianPageSpanHeight * 1.45);
            return averageConfidence < 0.75 && tallestSpan >= maskHeightFloor;
        }

        // Tesseract can emit a solid rectangle as a very short alphabetic token with a huge
        // bounding box (for example "Pe" across a full card-number blackout). Restrict this
        // heuristic to payment-card fields and require all three signals so genuinely unreadable
        // but value-shaped OCR still fails safe to Manual Review.
        if (type != EntityType.CREDIT_CARD_NUMBER || trimmed.chars().anyMatch(Character::isDigit)) {
            return false;
        }
        String alphaNumeric = trimmed.replaceAll("[^A-Za-z0-9]", "");
        if (alphaNumeric.isBlank() || alphaNumeric.length() > 3) {
            return false;
        }
        return averageConfidence < 0.35 && widestSpan >= 0.08;
    }

    private double medianSpanHeight(List<TextSpan> spans) {
        if (spans == null || spans.isEmpty()) {
            return 0.0;
        }
        List<Double> heights = spans.stream()
                .map(TextSpan::height)
                .filter(height -> height > 0.0)
                .sorted()
                .toList();
        if (heights.isEmpty()) {
            return 0.0;
        }
        int middle = heights.size() / 2;
        if ((heights.size() & 1) == 1) {
            return heights.get(middle);
        }
        return (heights.get(middle - 1) + heights.get(middle)) / 2.0;
    }

    private OcrToken findScoreTokenSameRow(List<OcrToken> tokens, int startIndex, OcrToken credit) {
        for (int j = startIndex; j < tokens.size(); j++) {
            OcrToken candidate = tokens.get(j);
            if (candidate.verticalCenter() - credit.verticalCenter() > SAME_ROW_CENTER_TOLERANCE) {
                break;
            }
            if (!sameVisualRow(credit, candidate) || candidate.left() <= credit.left()) {
                continue;
            }
            if (candidate.left() - credit.right() > 0.12) {
                break;
            }
            if ("score".equals(candidate.normalized())) {
                return candidate;
            }
        }
        return null;
    }

    private OcrToken nearestValueTokenToRight(List<OcrToken> tokens, OcrToken labelEnd) {
        OcrToken best = null;
        double bestScore = Double.MAX_VALUE;
        for (OcrToken candidate : tokens) {
            if (candidate.left() <= labelEnd.right()) {
                continue;
            }
            double gap = candidate.left() - labelEnd.right();
            if (gap > MAX_FIELD_VALUE_GAP) {
                continue;
            }

            double centerGap = Math.abs(candidate.verticalCenter() - labelEnd.verticalCenter());
            double adaptiveTolerance = Math.max(
                    VALUE_ROW_CENTER_TOLERANCE,
                    2.5 * Math.max(labelEnd.height(), candidate.height()));
            if (!sameVisualRow(labelEnd, candidate) && centerGap > adaptiveTolerance) {
                continue;
            }

            // Prefer the closest visual row first and horizontal distance second. This is more
            // tolerant of small Windows/Tesseract box shifts while still keeping adjacent form
            // rows separate.
            double score = (centerGap * 10.0) + gap;
            if (score < bestScore) {
                best = candidate;
                bestScore = score;
            }
        }
        return best;
    }

    private boolean sameVisualRow(OcrToken left, OcrToken right) {
        double overlap = Math.max(0.0,
                Math.min(left.bottom(), right.bottom()) - Math.max(left.top(), right.top()));
        double minHeight = Math.max(0.0001, Math.min(left.height(), right.height()));
        double overlapRatio = overlap / minHeight;
        double centerGap = Math.abs(left.verticalCenter() - right.verticalCenter());
        return overlapRatio >= 0.30 || centerGap <= SAME_ROW_CENTER_TOLERANCE;
    }

    private OcrToken token(String pageText, TextSpan span) {
        if (span.startOffset() < 0 || span.endOffset() > pageText.length()
                || span.endOffset() <= span.startOffset()) {
            return null;
        }
        String raw = pageText.substring(span.startOffset(), span.endOffset()).trim();
        if (raw.isBlank()) {
            return null;
        }
        String normalized = raw.toLowerCase(Locale.ROOT)
                .replaceAll("^[^a-z0-9]+|[^a-z0-9]+$", "");
        String normalizedNumeric = raw.replaceAll("[^0-9]", "");
        return new OcrToken(raw, normalized, normalizedNumeric,
                span.startOffset(), span.endOffset(),
                span.left(), span.top(), span.width(), span.height());
    }


    private boolean hasTypeOnPage(List<DetectedEntity> existing,
                                  List<DetectedEntity> newlyLocated,
                                  EntityType type,
                                  int pageNumber) {
        return existing.stream().anyMatch(entity ->
                entity.pageNumber() == pageNumber && parseType(entity.entityType()) == type)
                || newlyLocated.stream().anyMatch(entity ->
                entity.pageNumber() == pageNumber && parseType(entity.entityType()) == type);
    }

    private boolean hasExistingCoverage(List<DetectedEntity> existing,
                                        List<DetectedEntity> newlyLocated,
                                        EntityType type,
                                        int pageNumber,
                                        int valueStart,
                                        int valueEnd) {
        return existing.stream().anyMatch(entity -> overlaps(entity, type, pageNumber, valueStart, valueEnd))
                || hasNewCoverage(newlyLocated, type, pageNumber, valueStart, valueEnd);
    }

    private boolean hasNewCoverage(List<DetectedEntity> newlyLocated,
                                   EntityType type,
                                   int pageNumber,
                                   int valueStart,
                                   int valueEnd) {
        return newlyLocated.stream().anyMatch(entity -> overlaps(entity, type, pageNumber, valueStart, valueEnd));
    }

    private boolean overlaps(DetectedEntity entity,
                             EntityType type,
                             int pageNumber,
                             int valueStart,
                             int valueEnd) {
        if (entity.pageNumber() != pageNumber || parseType(entity.entityType()) != type) {
            return false;
        }
        return entity.startOffset() < valueEnd && valueStart < entity.endOffset();
    }

    private EntityType fieldType(String label) {
        String normalized = label.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
        if (normalized.equals("ssn") || normalized.startsWith("social security")) {
            return EntityType.SSN;
        }
        if (normalized.equals("dob") || normalized.equals("date of birth")) {
            return EntityType.DATE_OF_BIRTH;
        }
        if (normalized.contains("credit card") || normalized.equals("card number")) {
            return EntityType.CREDIT_CARD_NUMBER;
        }
        if (normalized.equals("credit score")) {
            return EntityType.CREDIT_SCORE;
        }
        return null;
    }

    private EntityType parseType(String raw) {
        if (raw == null) {
            return EntityType.CUSTOM;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if ("CREDIT_CARD".equals(normalized)) {
            normalized = "CREDIT_CARD_NUMBER";
        }
        try {
            return EntityType.valueOf(normalized);
        } catch (IllegalArgumentException e) {
            return EntityType.CUSTOM;
        }
    }

    private record OcrToken(String raw, String normalized, String normalizedNumeric,
                            int startOffset, int endOffset,
                            double left, double top, double width, double height) {
        double right() {
            return left + width;
        }

        double bottom() {
            return top + height;
        }

        double verticalCenter() {
            return top + (height / 2.0);
        }

        /** Offsets only: the token text may be a found value (task 0015). */
        @Override
        public String toString() {
            return "OcrToken[startOffset=" + startOffset + ", endOffset=" + endOffset + "]";
        }
    }

    private record SpatialScoreResult(DetectedEntity locatedEntity,
                                      boolean strongLabelSeen,
                                      boolean candidateSeen,
                                      boolean requiresReview,
                                      int valueStart,
                                      int valueEnd) {
        static SpatialScoreResult none() {
            return new SpatialScoreResult(null, false, false, false, -1, -1);
        }
    }

    private static final Pattern WORD = Pattern.compile("\\S+");

    private static volatile boolean valueAcrossMarks =
            Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.VALUE_ACROSS_MARKS_DEFAULT);

    /**
     * Whether a lone mark between two parts of a value is part of the value: a hand-written separator the reader split
     * off or misread ("3/ 14 ( 62" for 3/14/62, "123 - 45 - 6789"). Off: the value ends at the mark, and what follows it
     * stays readable.
     */
    static void valueAcrossMarks(boolean on) {
        valueAcrossMarks = on;
    }

    /**
     * How much of the text after a label is the value: its first word and the words right after it that carry digits
     * or a mask ("123 45 6789", "XXXX 1005"); never the rest of the row. With {@link #valueAcrossMarks} on, a mark of
     * one or two characters between two such words (each one space away) is taken in too.
     */
    static int valueLength(String rawValue) {
        List<int[]> words = new ArrayList<>();
        Matcher word = WORD.matcher(rawValue);
        while (word.find()) words.add(new int[] {word.start(), word.end()});
        int end = 0;
        for (int i = 0; i < words.size(); i++) {
            String text = rawValue.substring(words.get(i)[0], words.get(i)[1]);
            boolean valueLike = valueLike(text);
            if (i > 0 && words.get(i)[0] - end > 1) break;
            if (i > 0 && !valueLike) {
                if (valueAcrossMarks && mark(text) && i + 1 < words.size()
                        && words.get(i + 1)[0] - words.get(i)[1] <= 1
                        && valueLike(rawValue.substring(words.get(i + 1)[0], words.get(i + 1)[1]))) {
                    end = words.get(++i)[1];
                    continue;
                }
                break;
            }
            end = words.get(i)[1];
            if (!valueLike) break;
        }
        return end == 0 ? rawValue.length() : end;
    }

    private static boolean valueLike(String word) {
        return word.chars().anyMatch(c -> Character.isDigit(c) || c == 'X' || c == 'x' || c == '*');
    }

    /** One or two characters, neither a letter nor a digit: a separator ("/", "-", ".") or a reader's misreading of one. */
    private static boolean mark(String word) {
        return word.length() <= 2 && word.chars().noneMatch(Character::isLetterOrDigit);
    }

    /** Today, for the date checks of the label binding. */
    private static java.time.LocalDate today() {
        return java.time.LocalDate.now(java.time.ZoneOffset.UTC);
    }

    /**
     * Task 0105: with the value's place when OCR read one, and the label's; -1 where unknown. Offsets only.
     */
    record ReviewSignal(EntityType entityType, int pageNumber, double confidence, int valueStart, int valueEnd,
                        int labelStart, int labelEnd, FindingLocation.BoundingBox marks) {
        ReviewSignal(EntityType entityType, int pageNumber, double confidence, int valueStart, int valueEnd,
                     int labelStart, int labelEnd) {
            this(entityType, pageNumber, confidence, valueStart, valueEnd, labelStart, labelEnd, null);
        }

        ReviewSignal(EntityType entityType, int pageNumber, double confidence) {
            this(entityType, pageNumber, confidence, -1, -1, -1, -1);
        }
    }

    /** How many of the caption's line heights under it the value's place reaches. */
    static final double CAPTION_VALUE_LINES = 2.0;
    /** The value's place is at least this wide, as a share of the page. */
    static final double CAPTION_VALUE_MIN_WIDTH = 0.25;

    /**
     * The place under a caption where its value stands, when no OCR word stands there or right of the caption on its
     * row; null when a word does (the value was read, or the caption heads something else), or the caption has no place.
     */
    static FindingLocation.BoundingBox valueNotRead(PageText page, int labelStart, int labelEnd) {
        var placed = FindingLocationMapper.resolveBoundingBox(page, labelStart, labelEnd);
        if (placed.isEmpty()) return null;
        FindingLocation.BoundingBox label = placed.get();
        double lineHeight = label.height();
        double top = label.top() + label.height();
        double height = Math.min(1 - top, lineHeight * CAPTION_VALUE_LINES * FindingPlacements.FIELD_HEIGHT_FACTOR);
        double width = Math.min(0.98 - label.left(), Math.max(label.width(), CAPTION_VALUE_MIN_WIDTH));
        if (height <= 0 || width <= 0) return null;
        FindingLocation.BoundingBox under = FindingLocation.BoundingBox.of(label.left(), top, width, height);
        double rowCenter = label.top() + label.height() / 2;
        double labelRight = label.left() + label.width();
        for (TextSpan span : page.spans()) {
            if (span.startOffset() < labelEnd && labelStart < span.endOffset()) continue;
            double cx = span.left() + span.width() / 2, cy = span.top() + span.height() / 2;
            boolean besideOnRow = Math.abs(cy - rowCenter) <= lineHeight && span.left() >= labelRight
                    && span.left() - labelRight <= FindingPlacements.FIELD_WIDTH;
            boolean inPlace = cx >= under.left() && cx <= under.left() + under.width() && cy >= under.top()
                    && cy <= under.top() + under.height();
            if (besideOnRow || inPlace) return null;
        }
        return under;
    }

    /** E6: what is in a blank label's field area. */
    enum Field { BLANK, MARKS, UNKNOWN }

    /** E6: the field's state, and the box over its field area and the marks in it (marks only). */
    record FieldState(Field field, FindingLocation.BoundingBox box) { }

    /**
     * E6 (owner, after task 0164): a strong label whose value OCR read as nothing. The field area is the one a person
     * would get ({@link FindingPlacements#fieldArea}). Ink no OCR word explains in it: marks no reader could read, so a
     * person ({@code UNREADABLE_AFTER_LABEL}). Neither ink nor any OCR word in it, on a page whose ink was checked: a
     * truly blank field, nothing to find. Otherwise (a word OCR put elsewhere in the text, no ink check, no place for
     * the label): unknown, held as before ({@code LABEL_WITHOUT_VALUE}).
     */
    static FieldState blankField(PageText page, int labelStart, int labelEnd) {
        if (page == null || labelStart < 0 || labelEnd <= labelStart) return new FieldState(Field.UNKNOWN, null);
        boolean inkChecked = page.visualRegions().stream().anyMatch(r -> r.type() == VisualRegionType.INK_CHECKED);
        if (!inkChecked) return new FieldState(Field.UNKNOWN, null);
        var label = FindingLocationMapper.resolveBoundingBox(page, labelStart, labelEnd);
        if (label.isEmpty()) return new FieldState(Field.UNKNOWN, null);
        FindingLocation.BoundingBox area = FindingPlacements.fieldArea(label.get());
        double al = area.left(), at = area.top(), ar = al + area.width(), ab = at + area.height();
        for (TextSpan span : page.spans()) {
            if (span.startOffset() < labelEnd && labelStart < span.endOffset()) continue;
            double cx = span.left() + span.width() / 2, cy = span.top() + span.height() / 2;
            if (cx >= al && cx <= ar && cy >= at && cy <= ab) return new FieldState(Field.UNKNOWN, null);
        }
        double ml = al, mt = at, mr = ar, mb = ab;
        boolean marks = false;
        for (VisualRegion r : page.visualRegions()) {
            if (r.type() != VisualRegionType.UNEXPLAINED_INK) continue;
            double rl = r.left(), rt = r.top(), rr = rl + r.width(), rb = rt + r.height();
            if (rr <= al || rl >= ar || rb <= at || rt >= ab) continue;
            marks = true;
            ml = Math.min(ml, rl);
            mt = Math.min(mt, rt);
            mr = Math.max(mr, rr);
            mb = Math.max(mb, rb);
        }
        if (!marks) return new FieldState(Field.BLANK, null);
        return new FieldState(Field.MARKS, FindingLocation.BoundingBox.of(ml, mt, Math.min(mr, 1) - ml,
                Math.min(mb, 1) - mt));
    }

    record Evaluation(List<DetectedEntity> locatedEntities,
                      List<ReviewSignal> reviewSignals,
                      int strongLabelCount,
                      int spatialScoreCandidateCount,
                      int blankFields) {
        Evaluation {
            locatedEntities = List.copyOf(locatedEntities == null ? List.of() : locatedEntities);
            reviewSignals = List.copyOf(reviewSignals == null ? List.of() : reviewSignals);
        }

        Evaluation(List<DetectedEntity> locatedEntities, List<ReviewSignal> reviewSignals, int strongLabelCount,
                   int spatialScoreCandidateCount) {
            this(locatedEntities, reviewSignals, strongLabelCount, spatialScoreCandidateCount, 0);
        }
    }
}
