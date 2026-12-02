package com.securedoc.platform.application.detection.ownlabel;

/** Task 0162 (owner decision D4): where a label stands relative to its value. The only places that make it own. */
public enum LabelPlace {
    /** Before the value on the same row, with only filler between ("SSN: 123-45-6789", "born on July 17, 1971"). */
    SAME_ROW_BEFORE,
    /** Right after the value on its row, in brackets ("12-3456789 (EIN)"). */
    AFTER_IN_BRACKETS,
    /** Directly above the value: a form field's caption on the row above, starting over the value. */
    LINE_ABOVE,
    /** A column header further up in the same column (E10), the rows between being the column's other values. */
    COLUMN_HEADER,
    /** An ID card's field code with its label ("3 DOB", "4d DLN"). */
    ID_FIELD_CODE
}
