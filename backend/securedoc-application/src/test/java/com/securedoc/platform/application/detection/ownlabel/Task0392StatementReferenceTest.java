package com.securedoc.platform.application.detection.ownlabel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0392 (design chat 13 Dec 22:37; b1 round 20261214-000103, ts1w-25): the SSN-shaped look-alikes held for a person
 * (OTHER_LABEL_CLAIMS) under a business's own reference label. ts1w-25's two ("Confirmation No.", "Customer service
 * reference") are already business identifiers for 0313 (a); the maintenance-fee statements' "Statement reference"
 * (ts1w-02, ts1w-33) is added to the language pack. As printed before the value on its row in the traces.
 */
class Task0392StatementReferenceTest {

    @Test
    void ts1w25sLabelsAreBusinessIdentifiers() {
        assertTrue(LanguagePack.isBusinessIdentifier("held under Confirmation No."));
        assertTrue(LanguagePack.isBusinessIdentifier("Customer service reference"));
    }

    @Test
    void aStatementReferenceIsOneToo() {
        assertTrue(LanguagePack.isBusinessIdentifier("Statement reference"), "red before 0392");
        assertTrue(LanguagePack.isBusinessIdentifier("Statement Reference No."));
        assertFalse(LanguagePack.isBusinessIdentifier("Statement"), "the word alone is no label");
        assertFalse(LanguagePack.isBusinessIdentifier("Reference"), "as 0313: 'Reference' alone is not one");
        assertFalse(LanguagePack.isBusinessIdentifier("Mobile"), "the true SSN's hold in the replay stays");
    }
}
