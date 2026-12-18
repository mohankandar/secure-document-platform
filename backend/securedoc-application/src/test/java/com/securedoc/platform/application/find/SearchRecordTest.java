package com.securedoc.platform.application.find;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SearchRecordTest {

    @Test
    void engineAndSettingNamesAreWrittenInOrderAsJson() {
        SearchRecord record = SearchRecord.of(Map.of("visionPrompt", "vision-prompt-v5", "kindsList", "2026.12.1"),
                Map.of("policy.kindsOn", "CREDIT_CARD,SSN", "install.reading", "PYTHON"));
        assertEquals("{\"kindsList\":\"2026.12.1\",\"visionPrompt\":\"vision-prompt-v5\"}", record.enginesJson());
        assertEquals("{\"install.reading\":\"PYTHON\",\"policy.kindsOn\":\"CREDIT_CARD,SSN\"}", record.settingsJson());
    }

    @Test
    void aWordThatCouldBeAValueALinkOrAPathIsRefused() {
        for (String word : new String[] {"https://ai.example.test/v1", "Jane Example", "C:\\work\\in", "/srv/work",
                "", "a\"b"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> SearchRecord.of(Map.of("textModel", word), Map.of()), word);
            assertThrows(IllegalArgumentException.class,
                    () -> SearchRecord.of(Map.of(), Map.of("install.workFolder", word)), word);
        }
    }

    @Test
    void aNameThatIsNotAPlainNameIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> SearchRecord.of(Map.of("text model", "x"), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> SearchRecord.of(Map.of(), Map.of("1st", "x")));
    }
}
