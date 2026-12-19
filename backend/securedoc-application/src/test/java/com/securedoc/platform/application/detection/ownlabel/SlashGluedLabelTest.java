package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** A word of letters joined by slashes splits into its words, each with its share of the box, only around a label word. */
class SlashGluedLabelTest {

    private static PageWord word(String text) {
        return new PageWord(text, 0, text.length(), 100, 50, 10 * text.length(), 12, 0.9);
    }

    @Test
    void aSlashGluedLabelWordSplitsIntoItsWordsWithTheirShareOfTheBox() {
        List<PageWord> out = PageWords.slashSplit(List.of(word("NACIMIENTO/DATE")));
        assertEquals(List.of("NACIMIENTO", "DATE"), out.stream().map(PageWord::text).toList());
        assertEquals(100, out.get(0).left(), 1e-9);
        assertEquals(100, out.get(0).width(), 1e-9);
        assertEquals(210, out.get(1).left(), 1e-9);
        assertEquals(40, out.get(1).width(), 1e-9);
        assertEquals(11, out.get(1).start());
        assertEquals(15, out.get(1).end());
    }

    @Test
    void slashedWordsWithNoLabelWordStayWhole() {
        assertEquals(List.of("and/or"), PageWords.slashSplit(List.of(word("and/or"))).stream().map(PageWord::text).toList());
        assertEquals(List.of("14/03/1962"),
                PageWords.slashSplit(List.of(word("14/03/1962"))).stream().map(PageWord::text).toList());
    }

    private static List<String> texts(List<PageWord> words) {
        return PageWords.slashSplit(words).stream().map(PageWord::text).toList();
    }

    @Test
    void aPartKeepsItsHyphensAndItsClosingFullStop() {
        assertEquals(List.of("Pass-Nr.", "Passport"), texts(List.of(word("Pass-Nr./Passport"))));
    }

    @Test
    void aSlashedWordWhoseFirstPartEndsALabelPhraseWithTheWordBeforeItSplits() {
        assertEquals(List.of("Passport", "No.", "Passeport"), texts(List.of(word("Passport"), word("No./Passeport"))));
    }

    @Test
    void aShortFirstPartThatEndsNoLabelPhraseStaysWhole() {
        assertEquals(List.of("Kendra", "No./Passeport"), texts(List.of(word("Kendra"), word("No./Passeport"))));
    }

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        OwnLabelRule.idDateForms(false);
    }

    @AfterEach
    void switchOff() {
        OwnLabelRule.idDateForms(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.ID_DATE_FORMS_DEFAULT));
    }

    /** The number, in a larger type than its caption, runs on under the caption's second language. */
    private static final String PASSPORT_CAPTION = "Typ/Type/Type     Pass-Nr./Passport No./Passeport N\u00b0\n"
            + "P                     C01200347";

    private static Outcome passportNumber() {
        int at = PASSPORT_CAPTION.indexOf("C01200347");
        return OwnLabelRule.evaluate(EntityType.PASSPORT_NUMBER, PageWords.fromText(PASSPORT_CAPTION),
                ValuePlace.ofText(at, at + 9), LocalDate.of(2026, 12, 18));
    }

    @Test
    void aPassportCaptionOfThreeLanguagesLabelsTheNumberUnderIt() {
        OwnLabelRule.idDateForms(true);
        Outcome o = passportNumber();
        assertEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void switchedOffTheGluedCaptionLabelsNothing() {
        Outcome o = passportNumber();
        assertNotEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }
}
