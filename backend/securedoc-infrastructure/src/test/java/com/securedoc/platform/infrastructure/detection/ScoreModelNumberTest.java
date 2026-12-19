package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A credit report's score rows ("Bureau A FICO 2 696 1-800-555-0100"): the score model's number between "FICO" and the
 * score is part of the label with the switch on, so each score is covered; off, only a "4" (a filler word by chance)
 * let the label through. Made-up scores and phones.
 */
class ScoreModelNumberTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        OwnLabelRule.scoreModelNumber(false);
        // M1 batch 5 turned score-by-its-bureau on by default; it labels a score on a bureau's row by itself, so it is
        // held off here and this test sees the model number rule alone (ScoreByItsBureauTest covers that rule).
        OwnLabelRule.scoreByItsBureau(false);
        // M1 batch 7 turned score-column-rows on by default; it sends a score in a covered score's column to a person,
        // so it is held off here too (ScoreColumnRowsTest covers that rule).
        OwnLabelRule.scoreColumnRows(false);
    }

    @AfterEach
    void off() {
        OwnLabelRule.scoreModelNumber(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.SCORE_MODEL_NUMBER_DEFAULT));
        OwnLabelRule.scoreByItsBureau(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.SCORE_BY_ITS_BUREAU_DEFAULT));
        OwnLabelRule.scoreColumnRows(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.SCORE_COLUMN_ROWS_DEFAULT));
    }

    private static String report(String... models) {
        StringBuilder b = new StringBuilder("Scores\nBureau Model Score Phone\n");
        char bureau = 'A';
        int score = 690;
        for (String m : models) {
            b.append("Bureau ").append(bureau++).append(' ').append(m).append(' ').append(score++)
                    .append(" 1-800-555-010").append(bureau - 'A').append('\n');
        }
        return b.append("Tradelines (summary)").toString();
    }

    private String scores(String text) {
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals("CREDIT_SCORE")) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(text, e.startOffset(), e.endOffset()).append('@').append(e.confidence());
        }
        return b.toString();
    }

    @Test
    void offOnlyTheFourLetsTheLabelThrough() {
        assertEquals("691@0.95", scores(report("FICO 2", "FICO 4", "FICO 5")));
    }

    @Test
    void onEveryModelNumberIsPartOfTheLabel() {
        OwnLabelRule.scoreModelNumber(true);
        assertEquals("690@0.95 691@0.95 692@0.95", scores(report("FICO 2", "FICO 4", "FICO 5")));
        assertEquals("690@0.95", scores(report("VantageScore 4.0")));
    }

    @Test
    void onANumberWithoutAScoreLabelBeforeItIsNoLabel() {
        OwnLabelRule.scoreModelNumber(true);
        assertEquals("", scores(report("Model 2")));
        assertEquals("", scores(report("FICO 12")));
    }
}
