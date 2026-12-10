package com.securedoc.platform.application.detection.ownlabel;

/**
 * Task 0313 (b) (design chat 9 Dec 12:32/13:00, R2): a date's role decides its kind. A date with a role label right beside
 * it (expiry, issue, validity: {@link LanguagePack#DATE_ROLE}; or, on a page whose title names a card, the card field
 * codes 4a and 4b) is never a date of birth, a licence number or part of a card number. "Right beside" ({@link
 * BesideWords}): the words before it on its row end with the role ("Date of expiration 05 MAR 2031", "4b 12/03/2031"), or
 * the caption on the row directly above it holds it ("Válido hasta / Gültig bis / Geldig tot" over the date). Behind
 * {@code securedoc.detection.date-role.enabled}, default off; the callers ask only when it is on.
 */
public final class DateRole {

    private DateRole() {
    }

    /** True when the value at {@code place} has a role label right beside it. */
    public static boolean hasRole(PageWords page, ValuePlace place) {
        if (page == null || place == null) return false;
        String before = BesideWords.before(page, place);
        if (before != null) {
            String[] words = before.split(" ");
            if (LanguagePack.isCardDateRoleCode(words[words.length - 1])) return LanguagePack.namesCard(page.text());
            if (LanguagePack.isDateRole(before)) return true;
        }
        String caption = BesideWords.captionAbove(page, place);
        return caption != null && caption.chars().noneMatch(Character::isDigit) && LanguagePack.containsDateRole(caption);
    }
}
