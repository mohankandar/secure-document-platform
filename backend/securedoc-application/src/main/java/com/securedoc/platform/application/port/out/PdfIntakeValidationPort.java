package com.securedoc.platform.application.port.out;

import java.io.InputStream;

/** The PDF check every file passes before it is taken in: a PDF the server can open, its pages, what it holds. */
public interface PdfIntakeValidationPort {
    PdfInfo inspect(InputStream content);

    /**
     * @param pageCount its pages
     * @param risky     what it holds that can act on its own, counted by kind; {@link Risky#NONE} when not looked at
     */
    record PdfInfo(int pageCount, Risky risky) {
        public PdfInfo {
            if (pageCount < 1) throw new IllegalArgumentException("PDF must contain at least one page");
            risky = risky == null ? Risky.NONE : risky;
        }

        public PdfInfo(int pageCount) {
            this(pageCount, Risky.NONE);
        }
    }

    /**
     * What a PDF holds that can act on its own when opened, counted by kind only (never what it says): JavaScript,
     * automatic actions, embedded files, an XFA form. The file is taken in all the same; the delivered copy loses them.
     */
    record Risky(int javascript, int actions, int embeddedFiles, boolean xfa) {
        public static final Risky NONE = new Risky(0, 0, 0, false);

        public Risky {
            if (javascript < 0 || actions < 0 || embeddedFiles < 0) throw new IllegalArgumentException("A count is never below 0");
        }

        public boolean any() {
            return javascript > 0 || actions > 0 || embeddedFiles > 0 || xfa;
        }

        /** For an audit line: the counts by kind, nothing of the file. */
        public String detail() {
            return "javascript:" + javascript + ";actions:" + actions + ";embeddedFiles:" + embeddedFiles + ";xfa:" + xfa;
        }
    }
}
