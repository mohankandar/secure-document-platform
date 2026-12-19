package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.settings.DetectionSettings;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * A credit report lists each bureau with its score, in a table or as text: the score stands on the bureau's row or on
 * the line right under it, often with no "score" beside it ("Bureau A 712", or "Bureau B: FICO 4" then "722: phone").
 * On a page that names credit scores, a score there is that bureau's. Made-up reports and values only.
 */
class ScoreByItsBureauTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 19);

    /** A summary table whose cells the reader split into two lines each: name and score, then model and phone. */
    private static final String TABLE = String.join("\n",
            "MERGED INFILE CREDIT REPORT",
            "Scores",
            "Bureau      Score",
            "Model       Phone",
            "Bureau A    712",
            "FICO 2      1-800-555-0101",
            "Bureau B    698",
            "FICO 4      1-800-555-0102",
            "Bureau C    705",
            "FICO 5      1-800-555-0103");

    /** The same table read as text: each bureau's line, then its score glued to its phone, or in brackets after it. */
    private static final String TEXT_LIST = String.join("\n",
            "MERGED INFILE CREDIT REPORT",
            "Scores",
            "Bureau: Model",
            "Score: Phone",
            "FICO: 2 (Bureau A)",
            "741: 1-800-555-0101",
            "Bureau B: FICO 4",
            "1-800-555-0102 (722)",
            "Bureau C: FICO 5",
            "705: 1-800-555-0103");

    @BeforeEach
    void startOff() {
        OwnLabelRule.scoreByItsBureau(false);
    }

    @AfterEach
    void backToDefault() {
        OwnLabelRule.scoreByItsBureau(Boolean.parseBoolean(DetectionSettings.SCORE_BY_ITS_BUREAU_DEFAULT));
    }

    private static Outcome eval(String page, String value) {
        int at = page.indexOf(value);
        return OwnLabelRule.evaluate(EntityType.CREDIT_SCORE, PageWords.fromText(page),
                ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    private static void covered(String page, String value) {
        Outcome o = eval(page, value);
        assertEquals(Outcome.Decision.COVER, o.decision(), value + " " + o);
    }

    private static void notCovered(String page, String value) {
        Outcome o = eval(page, value);
        assertNotEquals(Outcome.Decision.COVER, o.decision(), value + " " + o);
    }

    @Test
    void aScoreOnItsBureausRowIsCovered() {
        OwnLabelRule.scoreByItsBureau(true);
        for (String score : new String[] {"712", "698", "705"}) covered(TABLE, score);
    }

    @Test
    void aScoreOnTheLineUnderItsBureauIsCoveredGluedOrInBrackets() {
        OwnLabelRule.scoreByItsBureau(true);
        for (String score : new String[] {"741", "722", "705"}) covered(TEXT_LIST, score);
    }

    @Test
    void switchedOffTheTextListsScoresAreNotCoveredAsBefore() {
        notCovered(TEXT_LIST, "722");
        notCovered(TEXT_LIST, "741");
    }

    @Test
    void aPageThatNamesNoCreditScoreHasNoBureauScore() {
        OwnLabelRule.scoreByItsBureau(true);
        notCovered("Visitor Bureau\nRoom 712, Harbor Building\nOpen weekdays", "712");
    }

    @Test
    void twoLinesUnderTheBureauIsTooFar() {
        OwnLabelRule.scoreByItsBureau(true);
        notCovered("Scores\nBureau A: FICO 2\nUpdated monthly\n712 accounts reviewed", "712");
    }

    @Test
    void aNumberUnderARowThatAlreadyHoldsItsScoreIsNotASecondScore() {
        OwnLabelRule.scoreByItsBureau(true);
        notCovered("Scores\nBureau A 712\n640 accounts reviewed", "640");
    }
}
