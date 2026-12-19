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
 * On a page titled as a driving licence, the bare word "LIC" or "LICENSE" labels the licence number ("LIC# 123456789").
 * Elsewhere, and with the switch off, such a word labels nothing, as before.
 */
class LicenceWordOnLicenceTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        OwnLabelRule.licenceWordOnLicence(false);
    }

    @AfterEach
    void off() {
        OwnLabelRule.licenceWordOnLicence(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.LICENCE_WORD_ON_LICENCE_DEFAULT));
    }

    private String licences(String text) {
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(new PageInput(1, text))).entities()) {
            if (!e.entityType().equals("DRIVERS_LICENSE_NUMBER")) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(text, e.startOffset(), e.endOffset());
        }
        return b.toString();
    }

    @Test
    void aBareLicenceWordOnALicencePageLabelsItsNumber() {
        String card = "TENNESSEE DRIVER LICENSE\nLIC# 123456789\nDOB 03/14/1962";
        assertEquals("", licences(card));
        OwnLabelRule.licenceWordOnLicence(true);
        assertEquals("123456789", licences(card));
        assertEquals("123456789", licences("TENNESSEE DRIVER LICENSE\nLICENSE NO. 123456789"));
        assertEquals("12345678", licences("DRIVER LICENSE\nCLASS D  LIC #12345678  EXP 03/14/2030"));
    }

    @Test
    void elsewhereABareLicenceWordLabelsNothing() {
        OwnLabelRule.licenceWordOnLicence(true);
        assertEquals("", licences("CONTRACTOR AGREEMENT\nLIC# 123456789"), "no licence title");
        assertEquals("", licences("IDENTIFICATION CARD\nLIC# 123456789"), "an ID card's title is no licence title");
        assertEquals("", licences("Business license 123456789 issued by the city."));
    }

    @Test
    void aDriversLicenceLabelElsewhereOnThePageIsNoLicenceTitle() {
        // a form that asks for a driver's licence number names one in a field label, not in its title: the other
        // licence numbers on it (a contractor's, a marriage licence's) stay readable
        OwnLabelRule.licenceWordOnLicence(true);
        String form = """
                Business license number: K7302215
                Contractor license K7302216
                Marriage license number 44712290
                Driver's license no. K7302217
                End of page""";
        assertEquals("K7302217", licences(form));
        assertEquals("D1234567", licences("APPLICANT DETAILS\nDriver License: D1234567 (see copy)\nLicense 44712290"),
                "its own label finds the driver's licence number; the bare word labels nothing");
    }

    @Test
    void theNamedLabelsAreFoundAsBeforeEitherWay() {
        assertEquals("123456789", licences("DL# 123456789"));
        OwnLabelRule.licenceWordOnLicence(true);
        assertEquals("123456789", licences("DL# 123456789"));
    }
}
