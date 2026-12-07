package com.securedoc.platform.application.casefields.check;

import com.documentplatform.fields.FieldSpec;
import com.documentplatform.fields.FieldType;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Kind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Task 0268 part 6: which fields the name rules apply to when the switch is on. */
class CaseFieldCheckKindsTest {

    private static Kind on(String label, FieldType type, String value) {
        FieldSpec.Builder b = FieldSpec.builder("f", label, type);
        if (type == FieldType.CUSTOM_PATTERN) b.pattern("[A-Za-z ]+"); // a custom pattern field needs its pattern
        FieldSpec spec = b.build();
        return CaseFieldCheckKinds.withNames(CaseFieldCheckKinds.kind(spec, false, List.of(value)), spec);
    }

    @Test
    void aPersonsNameIsTextOfWordsWhoseLabelSaysName() {
        assertEquals(Kind.NAME, on("Borrower name", FieldType.TEXT, "Maria Alvarez"));
        assertEquals(Kind.NAME, on("Name", FieldType.TEXT, "Maria Alvarez"));
        assertEquals(Kind.NAME, on("Owner Name (primary)", FieldType.CUSTOM_PATTERN, "Maria Alvarez"));
    }

    @Test
    void anythingElseKeepsItsKind() {
        assertEquals(Kind.WORDS, on("Branch", FieldType.TEXT, "North East"), "plain text that is no name");
        assertEquals(Kind.WORDS, on("Renamed product", FieldType.TEXT, "Fixed"), "'name' inside a word is not the word");
        assertEquals(Kind.WORDS, on("Owner name", FieldType.ADDRESS, "1 Main Street"));
        assertEquals(Kind.WORDS, on("Contact name", FieldType.EMAIL, "maria at example"));
        assertEquals(Kind.IDENTIFIER, on("Account name", FieldType.TEXT, "AB12"), "a value with a digit is no name");
        assertEquals(Kind.NOT_CHECKED, CaseFieldCheckKinds.withNames(Kind.NOT_CHECKED,
                FieldSpec.builder("f", "Borrower name", FieldType.TEXT).build()), "not printed stays not checked");
    }
}
