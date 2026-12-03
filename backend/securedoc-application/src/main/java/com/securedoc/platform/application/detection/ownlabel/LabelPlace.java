package com.securedoc.platform.application.detection.ownlabel;

/** Task 0162 (owner decision D4): where a label stands relative to its value. The only places that make it own. */
public enum LabelPlace {
    /** Before the value on the same row, with only filler between ("SSN: 123-45-6789", "born on July 17, 1971"). */
    SAME_ROW_BEFORE,
    /** Right after the value on its row, in brackets ("12-3456789 (EIN)", "1234 (last four of SSN)"). */
    AFTER_IN_BRACKETS,
    /**
     * Task 0167: right after the value on its row, only filler between, no number after it ("04/05/1961 is the
     * birthday"). A label followed by a number on its row starts the next field and is not this value's label.
     */
    AFTER_ON_ROW,
    /**
     * Task 0167: the last label at the foot of the page before, with no value of its kind after it there, for the first
     * number at the top of this page that nothing labels on its own page.
     */
    PREVIOUS_PAGE,
    /** Directly above the value: a form field's caption on the row above, starting over the value. */
    LINE_ABOVE,
    /** A column header further up in the same column (E10), the rows between being the column's other values. */
    COLUMN_HEADER,
    /** An ID card's field code with its label ("3 DOB", "4d DLN"). */
    ID_FIELD_CODE,
    /**
     * Task 0191: a caption printed directly below the line the value is written on, nothing else in its cell (a signature
     * block's "Date", "Date signed", "Print name"; a form's "Date of Birth" under its line).
     */
    CAPTION_BELOW
}
