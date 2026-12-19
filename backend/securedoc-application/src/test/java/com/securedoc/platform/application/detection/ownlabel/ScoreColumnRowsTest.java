package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.settings.DetectionSettings;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A credit report's score table names each score's bureau on its row. OCR may misread a bureau's name ("Exper1an") or
 * garble it past reading, and that row's score then had no label while the other bureaus' scores were covered: one
 * score left readable in a covered column. A misread name still names its row; a score with no name of its own, in the
 * same column as covered scores, goes to a person. Made-up reports and values only.
 */
class ScoreColumnRowsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 19);

    private static String table(String first, String second, String third) {
        return String.join("\n",
                "CONSUMER CREDIT REPORT",
                "Credit Scores",
                "Bureau / Model                    Score / Phone",
                "",
                "",
                pad(first) + "742",
                pad("FICO Score 8") + "(800) 000-0001",
                pad(second) + "738",
                pad("FICO Score 5") + "(800) 000-0002",
                pad(third) + "745",
                pad("VantageScore 3.0") + "(800) 000-0003");
    }

    private static String pad(String left) {
        return String.format("%-20s", left);
    }

    @BeforeEach
    void bureauRowsOn() {
        OwnLabelRule.scoreByItsBureau(true);
        OwnLabelRule.scoreColumnRows(true);
    }

    @AfterEach
    void backToDefault() {
        OwnLabelRule.scoreByItsBureau(Boolean.parseBoolean(DetectionSettings.SCORE_BY_ITS_BUREAU_DEFAULT));
        OwnLabelRule.scoreColumnRows(Boolean.parseBoolean(DetectionSettings.SCORE_COLUMN_ROWS_DEFAULT));
    }

    private static Outcome eval(String page, String value) {
        int at = page.indexOf(value);
        return OwnLabelRule.evaluate(EntityType.CREDIT_SCORE, PageWords.fromText(page),
                ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    @Test
    void aBureauNameWithADigitReadForALookAlikeLetterStillNamesItsRow() {
        String page = table("Exper1an", "Equ1fax", "TransUni0n");
        for (String score : new String[] {"742", "738", "745"}) {
            assertEquals(Outcome.Decision.COVER, eval(page, score).decision(), score);
        }
    }

    @Test
    void aScoreWhoseBureauNameCannotBeReadGoesToAPersonBesideItsCoveredColumn() {
        String page = table("Ex~p#r;n", "Equifax", "TransUnion");
        Outcome held = eval(page, "742");
        assertEquals(Outcome.Decision.PERSON, held.decision());
        assertEquals(ReasonCode.NO_OWN_LABEL, held.reason());
        assertEquals(Outcome.Decision.COVER, eval(page, "738").decision());
    }

    @Test
    void switchedOffAMisreadOrGarbledBureauNameLeavesItsScoreAsBefore() {
        OwnLabelRule.scoreColumnRows(false);
        assertEquals(Outcome.Decision.DROP, eval(table("Exper1an", "Equifax", "TransUnion"), "742").decision());
        assertEquals(Outcome.Decision.DROP, eval(table("Ex~p#r;n", "Equifax", "TransUnion"), "742").decision());
    }

    @Test
    void aWordThatFoldsToNoBureauNameNamesNoRow() {
        String page = String.join("\n", "Credit Scores", pad("Exper1ence") + "742", pad("FICO Score 8") + "(800) 000-0001");
        assertEquals(Outcome.Decision.DROP, eval(page, "742").decision());
    }

    @Test
    void aNumberInAnotherColumnBesideCoveredScoresIsNotHeld() {
        String page = table("Experian", "Equifax", "TransUnion") + "\n\nAccount Fees\n"
                + String.format("%-40s%s", "Annual fee", "395") + "\n"
                + "Note: all scores range from 300 to 850. A higher score means lower risk.";
        for (String other : new String[] {"395", "300", "850"}) {
            assertEquals(Outcome.Decision.DROP, eval(page, other).decision(), other);
        }
    }

    @Test
    void aScoreShapedPartOfALongerWordUnderACoveredScoreIsNotHeld() {
        String page = String.join("\n", "For Lender Use Only", "Credit Score (FICO 8)    Bureau", "815                      TransUnion",
                "You are authorizing us to obtain a consumer report under the Fair Credit Reporting Act.",
                "You have the right to request the name and address of any agency that furnished a report",
                "and to obtain a free copy within 60 days of the request, under the Act, Section",
                "604(a)(3)(A) permits a creditor to obtain a consumer report.");
        assertEquals(Outcome.Decision.COVER, eval(page, "815").decision());
        assertEquals(Outcome.Decision.DROP, eval(page, "604").decision(), "a section number, not a score");
    }

    @Test
    void aMarkAtTheEndOfAScoreDoesNotChangeItsForm() {
        String page = table("Ex~p#r;n", "Equifax", "TransUnion").replace("742", "742,").replace("738", "738.");
        assertEquals(Outcome.Decision.PERSON, eval(page, "742").decision());
    }

    @Test
    void aNumberFarDownTheSameColumnIsNotHeld() {
        String page = table("Experian", "Equifax", "TransUnion") + "\n".repeat(10) + pad("Members") + "512";
        assertEquals(Outcome.Decision.DROP, eval(page, "512").decision());
    }

    @Test
    void aColumnWithNoCoveredScoreHoldsNothing() {
        String page = table("Ex~p#r;n", "Eq#?f@x", "Tr&n$#n!@n");
        assertEquals(Outcome.Decision.DROP, eval(page, "742").decision());
    }
}
