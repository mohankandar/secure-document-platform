package com.securedoc.platform.application.detection.service;

import java.util.regex.Pattern;

/**
 * Task 0130 (D7): the one list of labels that name a business identifier ("Servicing Reference", "Form Reference",
 * "Account ref", "Member number"), so a value they own is not a card number or an SSN. The rule readers
 * ({@code LocalRuleBasedDetectionAdapter}) and the AI-path plausibility check ({@link SensitiveCandidatePlausibilityPolicy})
 * both use it; before, each had its own list with different words. The opt-in kinds' label competition
 * ({@code OptInPatternDetector}) keeps its own lists: there a label is one kind among others, not a veto.
 */
public final class BusinessIdentifierLabels {

    /** The words, as a regular-expression alternation (case is ignored where it is used). */
    public static final String WORDS = "contract|member|account|acct|loan|reference|ref|form|document|invoice|order|"
            + "routing|phone|telephone|fax|tel|servicing|confirmation|reservation|policy|claim|case|"
            + "tracking|serial|ticket|employee|student|patient|docket|file|batch|part|"
            + "lot|item|sku|model|plate|licen[cs]e|permit";

    /**
     * Tax-ID labels. They own the value right after them ({@link #OWNS_NEXT}), but they are not counted as a business
     * label elsewhere ({@link #ANYWHERE}): an "SSN or ITIN" field holds either, and the tax-ID kinds' own rules decide
     * (task 0047, "ITIN beats SSN").
     */
    public static final String TAX_ID_WORDS = "itin|ein|tin|tax\\s+id";

    private static final String SUFFIX = "\\.?\\s*(?:number|no\\.?|#|id|num)?";

    /** A business label anywhere in a text ("Account ref", "Form number"). */
    public static final Pattern ANYWHERE = Pattern.compile("(?i)(?<![a-z])(?:" + WORDS + ")" + SUFFIX + "(?![a-z])");

    /** A business or tax-ID label that ends the text: matched against the line before a value, it owns that value. */
    public static final Pattern OWNS_NEXT = Pattern.compile(
            "(?i)(?<![a-z])(?:" + WORDS + "|" + TAX_ID_WORDS + ")" + SUFFIX + "[\\s:#.]*$");

    private BusinessIdentifierLabels() {
    }
}
