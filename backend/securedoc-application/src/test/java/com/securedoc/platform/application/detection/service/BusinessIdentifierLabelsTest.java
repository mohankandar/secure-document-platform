package com.securedoc.platform.application.detection.service;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The business words come from the language pack; the patterns built from them find what the code's own list found. */
class BusinessIdentifierLabelsTest {

    /** The list as the code held it before the words moved to the pack. */
    private static final String CODE_LIST = "contract|member|account|acct|loan|reference|ref|form|document|invoice|order|"
            + "routing|phone|telephone|fax|tel|servicing|confirmation|reservation|policy|claim|case|"
            + "tracking|serial|ticket|employee|student|patient|docket|file|batch|part|"
            + "lot|item|sku|model|plate|licen[cs]e|permit";
    private static final String SUFFIX = "\\.?\\s*(?:number|no\\.?|#|id|num)?";
    private static final Pattern ANYWHERE_BEFORE = Pattern.compile("(?i)(?<![a-z])(?:" + CODE_LIST + ")" + SUFFIX + "(?![a-z])");
    private static final Pattern OWNS_NEXT_BEFORE = Pattern.compile(
            "(?i)(?<![a-z])(?:" + CODE_LIST + "|" + BusinessIdentifierLabels.TAX_ID_WORDS + ")" + SUFFIX + "[\\s:#.]*$");

    private static final List<String> TEXTS = List.of("Account ref 123-45-6789", "Form number: 4111 1111 1111 1111",
            "Licence # D1234567", "License No. 12345", "Telephone 555-123-4567", "Tel. 555 1234", "Referenced in the file",
            "The accountant's reference no. 77", "Member ID 123456789", "SSN 123-45-6789", "Policy num 1234",
            "Licensee 1234", "Part 2 of the form", "ITIN:", "Order #", "Reference", "nothing here", "Sku 12", "PERMIT NO.");

    @Test
    void theWordsFromThePackFindWhatTheCodesListFound() {
        for (String text : TEXTS) {
            assertEquals(spans(ANYWHERE_BEFORE, text), spans(BusinessIdentifierLabels.ANYWHERE, text), text);
            assertEquals(OWNS_NEXT_BEFORE.matcher(text).find(), BusinessIdentifierLabels.OWNS_NEXT.matcher(text).find(), text);
        }
    }

    private static List<String> spans(Pattern p, String text) {
        List<String> out = new ArrayList<>();
        Matcher m = p.matcher(text);
        while (m.find()) out.add(m.start() + "-" + m.end());
        return out;
    }
}
