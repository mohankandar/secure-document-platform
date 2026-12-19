package com.securedoc.platform.application.detection.ownlabel;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * With an identity document's date forms read, a word of letters joined by slashes is read as its words only when one
 * of them names a date of birth or an identity document's caption ("NACIMIENTO/DATE", "BIRTH/DATE"). Another kind's
 * slashed label stays one word ("SSN/ITIN"), and so do short joining words ("and/or").
 */
class SlashedCaptionSplitTest {

    @BeforeEach
    void on() {
        OwnLabelRule.idDateForms(true);
    }

    @AfterEach
    void backToDefault() {
        OwnLabelRule.idDateForms(Boolean.parseBoolean(
                com.securedoc.platform.application.settings.DetectionSettings.ID_DATE_FORMS_DEFAULT));
    }

    private static List<String> words(String text) {
        return PageWords.fromText(text).words().stream().map(PageWord::text).toList();
    }

    @Test
    void aBirthDateCaptionOfSeveralLanguagesIsReadAsItsWords() {
        assertEquals(List.of("FECHA", "DE", "NACIMIENTO", "DATE", "OF", "BIRTH", "DATE", "DE", "NAISSANCE"),
                words("FECHA DE NACIMIENTO/DATE OF BIRTH/DATE DE NAISSANCE"));
    }

    @Test
    void anotherKindsSlashedLabelStaysOneWord() {
        assertEquals(List.of("SSN/ITIN", "412-55-7531"), words("SSN/ITIN 412-55-7531"));
        assertEquals(List.of("and/or", "both"), words("and/or both"));
    }
}
