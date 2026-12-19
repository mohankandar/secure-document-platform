package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which on kinds have a value in a barcode's decoded text, through the kinds' own shape checks. Made-up values only. */
class BarcodeValuesTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 17);
    private static final Set<EntityType> ON = EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
            EntityType.CREDIT_CARD_NUMBER);

    @Test
    void aValueAnywhereInTheTextIsFoundAsItsKind() {
        assertEquals(Set.of(EntityType.SSN), BarcodeValues.onKindsIn("https://x.example/a?ssn=123-45-6789&b=1", ON, TODAY));
        assertEquals(Set.of(EntityType.CREDIT_CARD_NUMBER),
                BarcodeValues.onKindsIn("PAY 4111 1111 1111 1111 NOW", ON, TODAY), "digit groups split by spaces");
        assertEquals(Set.of(EntityType.DATE_OF_BIRTH), BarcodeValues.onKindsIn("DCSSAMPLE\nDBB19700101\n", ON, TODAY),
                "a licence's field code and a date without separators");
        assertEquals(Set.of(EntityType.DATE_OF_BIRTH), BarcodeValues.onKindsIn("DBB01011970", ON, TODAY), "MMDDYYYY");
    }

    @Test
    void nothingOfAnOnKindIsNothing() {
        assertEquals(Set.of(), BarcodeValues.onKindsIn("https://example.com/track/ABCDEF", ON, TODAY));
        assertEquals(Set.of(), BarcodeValues.onKindsIn("4111 1111 1111 1112", ON, TODAY), "fails the card check");
        assertEquals(Set.of(), BarcodeValues.onKindsIn("EXP 20301231", ON, TODAY), "a date in the future is no birth");
        assertEquals(Set.of(), BarcodeValues.onKindsIn("123-45-6789", Set.of(), TODAY), "no kind on");
        assertEquals(Set.of(), BarcodeValues.onKindsIn(null, ON, TODAY));
        assertEquals(Set.of(), BarcodeValues.onKindsIn("900-12-3456", EnumSet.of(EntityType.SSN), TODAY),
                "9xx is an ITIN's, never an SSN");
    }
}
