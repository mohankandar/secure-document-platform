package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.PdfRedactionPort.Quad;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * T37: the final check never excuses a digit by a turned cover's upright box (its corners are not black). A turned
 * cover is left out of the covers a readable digit is excused by; an upright cover is kept as before.
 */
class TurnedCoverSecondCheckTest {

    /** A band at about 10 degrees across the box (0.2, 0.3)-(0.5, 0.36): high on the left, low on the right. */
    private static final Quad BAND = new Quad(0.20, 0.30, 0.50, 0.34, 0.50, 0.36, 0.20, 0.32);

    @Test
    void aTurnedCoverIsNotAnExcuseForADigitInItsCorners() {
        RedactionTarget upright = new RedactionTarget(1, 0.1, 0.1, 0.1, 0.02);
        RedactionTarget turned = new RedactionTarget(1, 0.2, 0.3, 0.3, 0.06).turnedTo(BAND);
        List<BoundingBox> covers = SecondCheck.covers(List.of(upright, turned), 1);

        assertEquals(1, covers.size(), "only the upright cover excuses a digit");
        assertEquals(0.1, covers.get(0).left(), 1e-12);
    }
}
