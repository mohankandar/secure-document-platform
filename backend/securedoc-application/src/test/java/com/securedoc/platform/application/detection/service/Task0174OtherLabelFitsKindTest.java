package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.Outcome;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0174 (design chat 16:45): a label of another sensitive kind claims a value only when the value fits that kind; a
 * rule-out label (Ref, Loan #, ISS, phone) claims whatever it labels, as before (E2). Made-up values.
 */
class Task0174OtherLabelFitsKindTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v2", "d".repeat(64));

    @Test
    void thePhotoIdDateOfBirthUnderTheCardTitleGoesToAPerson() {
        // The card's title read as a column header, "3 DOB" not read, the date below it: a date is no licence number.
        PageText card = new Page().row(0.118, "STATE", 0.212, "OF", 0.294, "FL", 0.333, "DRIVER", 0.380, "LICENSE", 0.472)
                .row(0.197, "04/05/1961", 0.380).build();
        List<Candidate> dob = vision(card, Kind.DATE_OF_BIRTH, 0.375, 0.192, 0.09, 0.022);
        assertEquals(1, dob.size(), "proposed, no longer dropped as OTHER_LABEL");
        assertEquals(FindingPlacement.LABEL_NOT_RECOGNISED, dob.get(0).placement().reason());
        // The rules alone still drop it (D3: a weak shape and no label of its own); never covered on its own.
        Outcome rules = OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, PageWords.fromPageText(card),
                ValuePlace.ofText(card.text().indexOf("04/05"), card.text().indexOf("04/05") + 10), TODAY);
        assertTrue(rules.dropped());
    }

    @Test
    void aRealLicenceNumberUnderItsLabelIsStillALicence() {
        String page = "DL # D1234567";
        Outcome dl = OwnLabelRule.evaluate(EntityType.DRIVERS_LICENSE_NUMBER, PageWords.fromText(page),
                ValuePlace.ofText(5, 13), TODAY);
        assertEquals(Outcome.cover("DL"), dl);
        // A 9-digit number under "DL #" fits a licence: the label still claims it from an SSN proposal.
        String nine = "DL # 412557531";
        assertTrue(OwnLabelRule.evaluateProposal(EntityType.SSN, PageWords.fromText(nine), ValuePlace.ofText(5, 14),
                TODAY).dropped());
        assertEquals("OTHER_LABEL", OwnLabelRule.proposalDropReason(EntityType.SSN, PageWords.fromText(nine),
                ValuePlace.ofText(5, 14), TODAY));
    }

    @Test
    void ruleOutLabelsStillClaimWhatTheyLabel() {
        String loan = "Loan # 4410098765";
        assertEquals("OTHER_LABEL", OwnLabelRule.proposalDropReason(EntityType.BANK_ACCOUNT_NUMBER,
                PageWords.fromText(loan), ValuePlace.ofText(7, 17), TODAY));
        String iss = "ISS 04/05/1961";
        assertTrue(OwnLabelRule.evaluateProposal(EntityType.DATE_OF_BIRTH, PageWords.fromText(iss),
                ValuePlace.ofText(4, 14), TODAY).dropped(), "an issue date is not a date of birth");
        String phone = "Verified by phone: 412557531 (SSN)";
        assertEquals(ReasonCode.TWO_LABELS_CLAIM, OwnLabelRule.evaluate(EntityType.SSN, PageWords.fromText(phone),
                ValuePlace.ofText(19, 28), TODAY).reason());
    }

    @Test
    void twoSensitiveLabelsThatBothFitStillGoToAPerson() {
        // "SSN" and "Account" over nine digits: both fit, a person decides.
        String both = "SSN Account\n412557531";
        assertEquals(ReasonCode.TWO_LABELS_CLAIM, OwnLabelRule.evaluate(EntityType.SSN, PageWords.fromText(both),
                ValuePlace.ofText(12, 21), TODAY).reason());
        // "SSN" over a date: the SSN label does not fit, the date's own label decides.
        String dob = "DOB SSN\n04/05/1961";
        assertEquals(Outcome.cover("DOB"), OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, PageWords.fromText(dob),
                ValuePlace.ofText(8, 18), TODAY));
    }

    // ----------------------------------------------------------------------------------------------------- helpers

    private static List<Candidate> vision(PageText page, Kind kind, double l, double t, double w, double h) {
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(new VisionPageResult.Item(kind,
                BoundingBox.of(l, t, w, h))), false), policy(), page, false, TODAY);
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.DRIVERS_LICENSE_NUMBER, EntityType.BANK_ACCOUNT_NUMBER), 0.8, ReviewMode.UNCERTAIN_ONLY, true,
                Instant.now());
    }

    /** A read page built row by row: word, left, word, left, … at the row's top. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page row(double top, Object... wordsAndLefts) {
            if (!text.isEmpty()) text.append('\n');
            for (int i = 0; i < wordsAndLefts.length; i += 2) {
                String word = (String) wordsAndLefts[i];
                double left = (Double) wordsAndLefts[i + 1];
                if (i > 0) text.append(' ');
                int start = text.length();
                text.append(word);
                double width = i + 3 < wordsAndLefts.length
                        ? Math.min(0.0075 * word.length(), (Double) wordsAndLefts[i + 3] - left - 0.004)
                        : 0.0075 * word.length();
                spans.add(new TextSpan(start, text.length(), left, top, width, 0.012, 0.9));
            }
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
