package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.document.Page;

import java.io.InputStream;
import java.util.List;
import java.util.Objects;

/**
 * Task 0151: opens a kept original PDF and says whether a person can redact it by hand: its pages (number and size in
 * points, as text extraction measures them), or why not. Only the file is judged, never the step that failed.
 */
public interface OriginalPdfPagesPort {

    /** The original's pages, or the {@link Problem}; never throws for a bad file. */
    Result read(InputStream content);

    /** Why the file itself can't be continued by hand. */
    enum Problem {
        /** The file doesn't open as a PDF. */
        DAMAGED,
        /** The file is password-protected. */
        PASSWORD_PROTECTED,
        /** The file opens but has no pages. */
        NO_PAGES
    }

    record Result(List<Page> pages, Problem problem) {
        public Result {
            pages = pages == null ? List.of() : List.copyOf(pages);
            if (problem == null && pages.isEmpty()) problem = Problem.NO_PAGES;
            if (problem != null) pages = List.of();
        }

        public static Result of(List<Page> pages) {
            return new Result(Objects.requireNonNull(pages), null);
        }

        public static Result refused(Problem problem) {
            return new Result(List.of(), Objects.requireNonNull(problem));
        }

        public boolean opens() {
            return problem == null;
        }
    }
}
