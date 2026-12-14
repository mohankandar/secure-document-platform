package com.securedoc.platform.application.port.out;

import com.securedoc.platform.application.record.RedactionRecord;

/**
 * Task 0294 (R7): lays out a document's redaction record as a PDF an auditor can read. Built in memory, never stored;
 * fonts from the application's own resources. The record's SHA-256 is printed on every page.
 */
public interface RedactionRecordPdfPort {

    byte[] render(RedactionRecord record);
}
