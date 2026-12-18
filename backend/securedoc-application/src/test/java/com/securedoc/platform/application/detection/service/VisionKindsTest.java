package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VisionKindsTest {

    @Test
    void onlyTheKindsThatAreOnAreAsked() {
        assertEquals(EnumSet.of(Kind.SSN, Kind.DATE_OF_BIRTH, Kind.CREDIT_CARD_NUMBER, Kind.CVV),
                VisionKinds.asked(EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH, EntityType.CREDIT_CARD_NUMBER,
                        EntityType.CVV)));
    }

    @Test
    void aPictureKindThatStandsForSeveralIsAskedWhenAnyOfThemIsOn() {
        assertEquals(EnumSet.of(Kind.SSN), VisionKinds.asked(EnumSet.of(EntityType.ITIN)));
        assertEquals(EnumSet.of(Kind.GOVERNMENT_ID), VisionKinds.asked(EnumSet.of(EntityType.PASSPORT_NUMBER)));
        assertEquals(EnumSet.of(Kind.GOVERNMENT_ID), VisionKinds.asked(EnumSet.of(EntityType.DRIVERS_LICENSE_NUMBER)));
    }

    @Test
    void nothingOnAsksNothing() {
        assertEquals(EnumSet.noneOf(Kind.class), VisionKinds.asked(EnumSet.noneOf(EntityType.class)));
    }
}
