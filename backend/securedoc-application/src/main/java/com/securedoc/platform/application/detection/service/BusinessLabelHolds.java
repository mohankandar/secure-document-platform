package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.BesideWords;
import com.securedoc.platform.application.detection.ownlabel.Evidence;
import com.securedoc.platform.application.detection.ownlabel.LabelPlace;
import com.securedoc.platform.application.detection.ownlabel.LanguagePack;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.detection.ownlabel.ValueShape;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.domain.finding.EntityType;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Task 0313 (a) (design chat 9 Dec 12:32/13:00, R2): an SSN-shaped value whose only label is a business's own reference
 * ("Service Reference", "Reservation Confirmation", "Account Reference"), right beside it, is a business's number, not
 * an SSN. It is no finding: neither covered nor offered to a person. Today the own-label rule holds it for a person
 * ({@code OTHER_LABEL_CLAIMS}). The stand-in reviewer of the owner's runs then covers it as an SSN (over-redaction), and
 * it is ts1w's largest Review cause.
 *
 * <p>Safe direction: a hold is let go only when every one of these holds:</p>
 * <ol>
 *   <li>the own-label rule held it as {@code OTHER_LABEL_CLAIMS} (so no own SSN label, no two labels, no near miss of
 *   one: those carry other reasons);</li>
 *   <li>its kind is SSN or ITIN;</li>
 *   <li>the other label, as the rule finds it again on the page, stands right beside the value: before it on its row or
 *   the caption directly above it ({@link #BESIDE});</li>
 *   <li>the words printed at that place ({@link BesideWords}) are a business identifier of the language pack
 *   ({@link LanguagePack#isBusinessIdentifier});</li>
 *   <li>the same digits are not an SSN finding anywhere else in the document under any other reason or none (a cover,
 *   an own label, another hold). The case-wide form of this proof is a later step at the case gate.</li>
 * </ol>
 * Anything else stays as it was. Behind {@code securedoc.detection.other-label-beats-shape.enabled}, default off.
 */
public final class BusinessLabelHolds {

    /** The places that are right beside a value. */
    static final Set<LabelPlace> BESIDE = EnumSet.of(LabelPlace.SAME_ROW_BEFORE, LabelPlace.LINE_ABOVE);

    private static final Set<String> KINDS = Set.of(EntityType.SSN.name(), EntityType.ITIN.name());

    private BusinessLabelHolds() {
    }

    /** {@code entities} without the holds that are a business's own number (no keys: decided within the document). */
    static List<DetectedEntity> withoutBusinessNumbers(List<DetectedEntity> entities, Map<Integer, PageText> pages,
                                                       LocalDate today) {
        Set<DetectedEntity> business = businessNumbers(entities, pages, today);
        return entities.stream().filter(e -> !business.contains(e)).toList();
    }

    /** The holds of {@code entities} that are a business's own number, as far as this document can tell. */
    public static Set<DetectedEntity> businessNumbers(List<DetectedEntity> entities, Map<Integer, PageText> pages,
                                               LocalDate today) {
        Map<String, Integer> ssnDigits = new HashMap<>();
        for (DetectedEntity e : entities) {
            if (!KINDS.contains(e.entityType())) continue;
            String digits = digits(e, pages);
            if (digits != null && !digits.isEmpty()) ssnDigits.merge(digits, 1, Integer::sum);
        }
        Map<Integer, PageWords> words = new HashMap<>();
        Set<DetectedEntity> business = new java.util.HashSet<>();
        for (DetectedEntity e : entities) {
            if (businessNumber(e, pages, words, ssnDigits, today)) business.add(e);
        }
        return Set.copyOf(business);
    }

    private static boolean businessNumber(DetectedEntity e, Map<Integer, PageText> pages, Map<Integer, PageWords> words,
                                          Map<String, Integer> ssnDigits, LocalDate today) {
        if (!KINDS.contains(e.entityType()) || !ReasonCode.OTHER_LABEL_CLAIMS.name().equals(e.reasonCode())) return false;
        if (e.labelWords() == null || e.labelWords().isBlank()) return false;
        PageText page = pages.get(e.pageNumber());
        String digits = digits(e, pages);
        if (page == null || digits == null || ssnDigits.getOrDefault(digits, 0) > 1) return false;
        EntityType kind = EntityType.valueOf(e.entityType());
        PageWords pageWords = words.computeIfAbsent(e.pageNumber(), n -> PageWords.fromPageText(page));
        ValuePlace place = ValuePlace.ofText(e.startOffset(), e.endOffset());
        String text = page.text().substring(e.startOffset(), Math.min(e.endOffset(), page.text().length()));
        ValueShape shape = OwnLabelRule.shapeOf(kind, text, today);
        Evidence evidence = OwnLabelRule.evidence(kind, shape, pageWords, place, false);
        if (evidence.hasOwnLabel() || !evidence.hasOtherLabel() || !BESIDE.contains(evidence.otherLabel().place())) {
            return false;
        }
        // The rule's label table may know the phrase only in part ("Reference" of "Service Reference"): the words as
        // printed beside the value, at the place the rule found its label, decide.
        String printed = evidence.otherLabel().place() == LabelPlace.SAME_ROW_BEFORE
                ? BesideWords.before(pageWords, place) : BesideWords.captionAbove(pageWords, place);
        return LanguagePack.isBusinessIdentifier(printed);
    }

    private static String digits(DetectedEntity e, Map<Integer, PageText> pages) {
        PageText page = pages.get(e.pageNumber());
        if (page == null || e.startOffset() < 0 || e.startOffset() >= e.endOffset()
                || e.endOffset() > page.text().length()) {
            return null;
        }
        return page.text().substring(e.startOffset(), e.endOffset()).replaceAll("\\D", "");
    }
}
