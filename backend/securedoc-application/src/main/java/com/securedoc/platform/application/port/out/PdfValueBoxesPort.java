package com.securedoc.platform.application.port.out;

import java.io.InputStream;
import java.util.List;

/**
 * Task 0156 (D20): where a value stands on one page of a PDF, as boxes the page viewer draws (fractions of the page,
 * top-left origin), read from the page's text layer. The value is matched as the case-field check matches it (letters
 * and digits; separators and OCR look-alikes ignored). Nothing found, or a page that can't be read: no box (the page is
 * then shown without a highlight). The value is never logged.
 */
public interface PdfValueBoxesPort {

    /** One box: left, top, width and height as fractions (0 to 1) of the page. */
    record Box(double left, double top, double width, double height) { }

    List<Box> find(InputStream pdf, int pageNumber, String value);
}
