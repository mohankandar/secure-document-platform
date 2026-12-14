package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0313 (design chat 9 Dec 13:00): the language pack's first lists (one resource a language) and the date role. Made-up
 * pages; word places as a scanned card gives them.
 */
class Task0313LanguagePackDateRoleTest {

    @Test
    @DisplayName("the pack: every list has phrases, read from every language's resource")
    void listsAreRead() {
        assertFalse(LanguagePack.BUSINESS_IDENTIFIER.isEmpty());
        assertFalse(LanguagePack.DATE_ROLE.isEmpty());
        assertFalse(LanguagePack.CARD_TITLE.isEmpty());
        assertFalse(LanguagePack.CARD_DATE_ROLE_CODE.isEmpty());
        assertTrue(LanguagePack.isDateRole("Geldig tot"), "nl");
        assertTrue(LanguagePack.isDateRole("Gültig bis"), "de, accent dropped");
        assertTrue(LanguagePack.isDateRole("Validade"), "pt");
    }

    @Test
    @DisplayName("the pack fails closed: a key no language has stops the load")
    void emptyListFailsClosed() {
        assertThrows(IllegalStateException.class, () -> LanguagePack.load("no-such-list"));
    }

    @Test
    @DisplayName("business identifiers: whole phrases, a trailing 'No.' or '#' allowed; 'Reference' alone is not one")
    void businessIdentifiers() {
        assertTrue(LanguagePack.isBusinessIdentifier("Service Reference:"));
        assertTrue(LanguagePack.isBusinessIdentifier("Reservation Confirmation No."));
        assertTrue(LanguagePack.isBusinessIdentifier("Account Reference #"));
        assertTrue(LanguagePack.isBusinessIdentifier("Número de reserva"));
        assertFalse(LanguagePack.isBusinessIdentifier("Reference"));
        assertFalse(LanguagePack.isBusinessIdentifier("Social Security Number"));
        assertFalse(LanguagePack.isBusinessIdentifier(null));
    }

    @Test
    @DisplayName("date roles: expiry, issue, validity in each language; a birth label is none")
    void dateRoles() {
        assertTrue(LanguagePack.isDateRole("Date of expiration"));
        assertTrue(LanguagePack.isDateRole("Exp."));
        assertTrue(LanguagePack.isDateRole("Válido hasta /"));
        assertTrue(LanguagePack.containsDateRole("Válido hasta / Gültig bis / Geldig tot"));
        assertFalse(LanguagePack.isDateRole("Date of birth"));
        assertFalse(LanguagePack.isDateRole("Fecha de nacimiento"));
        assertFalse(LanguagePack.isDateRole("Date"));
        assertTrue(LanguagePack.namesCard("CARTEIRA NACIONAL DE HABILITACAO"));
        assertTrue(LanguagePack.isCardDateRoleCode("4b"));
        assertFalse(LanguagePack.isCardDateRoleCode("4d"));
        assertFalse(LanguagePack.isCardDateRoleCode("3"));
    }

    // ---------------------------------------------------------------------------------------------- the date role

    private record W(String text, double left, double top) {
    }

    /** A page from words; each word 0.012 wide a character, 0.015 high. */
    private static PageWords page(W... words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        double row = -1;
        for (W w : words) {
            if (!text.isEmpty()) text.append(w.top() != row ? '\n' : ' ');
            row = w.top();
            int start = text.length();
            text.append(w.text());
            spans.add(new TextSpan(start, text.length(), w.left(), w.top(), 0.012 * w.text().length(), 0.015, 0.95));
        }
        return PageWords.fromPageText(new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9));
    }

    private static boolean role(PageWords page, String value) {
        int at = page.text().indexOf(value);
        return DateRole.hasRole(page, ValuePlace.ofText(at, at + value.length()));
    }

    @Test
    @DisplayName("a caption over the date: 'Date of expiration' gives it a role, 'Date of birth' none")
    void captionAbove() {
        PageWords passport = page(
                new W("Date", 0.40, 0.30), new W("of", 0.46, 0.30), new W("birth", 0.49, 0.30),
                new W("15.03.1980", 0.40, 0.32),
                new W("Date", 0.40, 0.36), new W("of", 0.46, 0.36), new W("expiration", 0.49, 0.36),
                new W("05.03.2031", 0.40, 0.38));
        assertTrue(role(passport, "05.03.2031"));
        assertFalse(role(passport, "15.03.1980"));
    }

    @Test
    @DisplayName("a caption in three languages over the date ('Válido hasta / Gültig bis / Geldig tot')")
    void multilingualCaption() {
        PageWords card = page(
                new W("Fecha", 0.30, 0.40), new W("de", 0.37, 0.40), new W("nacimiento", 0.40, 0.40),
                new W("14.07.1983", 0.30, 0.42),
                new W("Válido", 0.30, 0.46), new W("hasta", 0.38, 0.46), new W("/", 0.45, 0.46),
                new W("Gültig", 0.47, 0.46), new W("bis", 0.55, 0.46),
                new W("11.02.2031", 0.30, 0.48));
        assertTrue(role(card, "11.02.2031"));
        assertFalse(role(card, "14.07.1983"));
    }

    @Test
    @DisplayName("before the date on its row: 'Exp' or, on a card's page, the field code 4b")
    void beforeOnTheRow() {
        PageWords line = page(new W("DOB", 0.10, 0.20), new W("01/02/1980", 0.16, 0.20),
                new W("Exp", 0.40, 0.20), new W("01/02/2030", 0.45, 0.20));
        assertTrue(role(line, "01/02/2030"));
        assertFalse(role(line, "01/02/1980"), "the birth label before it, and a number between: no role");
        PageWords licence = page(new W("CARTEIRA", 0.10, 0.05), new W("NACIONAL", 0.22, 0.05), new W("DE", 0.34, 0.05),
                new W("HABILITACAO", 0.37, 0.05),
                new W("3", 0.10, 0.20), new W("14/07/1983", 0.13, 0.20),
                new W("4b", 0.10, 0.24), new W("02/05/2031", 0.14, 0.24));
        assertTrue(role(licence, "02/05/2031"));
        assertFalse(role(licence, "14/07/1983"));
        PageWords schedule = page(new W("Schedule", 0.10, 0.05), new W("4b", 0.10, 0.24), new W("02/05/2031", 0.14, 0.24));
        assertFalse(role(schedule, "02/05/2031"), "4b counts only on a card's page");
    }

    @Test
    @DisplayName("no word boxes: the text before the date on its line, or a short line before it")
    void textOnly() {
        PageWords line = PageWords.fromText("Issued 01/02/2020 Born 03/04/1975\n");
        assertTrue(role(line, "01/02/2020"));
        assertFalse(role(line, "03/04/1975"));
        PageWords caption = PageWords.fromText("Valid until\n01/02/2030\nDate of birth\n03/04/1975\n");
        assertTrue(role(caption, "01/02/2030"));
        assertFalse(role(caption, "03/04/1975"));
    }
}
