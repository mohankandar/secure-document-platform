package com.securedoc.platform.application.review.service;

import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.ReviewCaseQueue;
import com.securedoc.platform.application.port.out.ReviewCaseQueue.Cursor;
import com.securedoc.platform.application.port.out.ReviewCaseQueue.ReviewCase;
import com.securedoc.platform.application.port.out.ReviewCaseQueue.Totals;
import com.securedoc.platform.domain.identity.TenantId;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0186 (with 0158, LV-025; owner 1 Dec 14:05): Review lists the cases in Review, 50 a page, never split, in the
 * Review order, with each case's true open-finding count and its held field check, and the true totals. The open
 * case's findings come from the review items of that one case.
 */
public final class ReviewCasesService {

    /** Cases a page (owner 1 Dec 14:05). */
    public static final int PAGE_SIZE = 50;

    /** One page of cases, the totals and the cursor of the next page (none on the last). */
    public record ReviewCasesPage(List<ReviewCase> cases, Totals totals, Optional<String> next) {
        public ReviewCasesPage {
            cases = List.copyOf(cases);
            Objects.requireNonNull(totals);
            Objects.requireNonNull(next);
        }
    }

    private final ReviewCaseQueue queue;

    public ReviewCasesService(ReviewCaseQueue queue) {
        this.queue = Objects.requireNonNull(queue);
    }

    /** The page after {@code cursor} (the first page when blank). One more case is read to know whether a next page exists. */
    public ReviewCasesPage list(TenantId tenantId, String cursor) {
        Objects.requireNonNull(tenantId);
        Optional<Cursor> after = cursor == null || cursor.isBlank() ? Optional.empty() : Optional.of(decode(cursor));
        List<ReviewCase> read = queue.page(tenantId, after, PAGE_SIZE + 1);
        List<ReviewCase> cases = read.size() > PAGE_SIZE ? read.subList(0, PAGE_SIZE) : read;
        Optional<String> next = read.size() > PAGE_SIZE ? Optional.of(encode(cases.get(cases.size() - 1).cursor()))
                : Optional.empty();
        return new ReviewCasesPage(cases, queue.totals(tenantId), next);
    }

    private static final Pattern CURSOR = Pattern.compile("^([1-9])\\.(-?\\d{1,19})\\.(\\d{1,9})\\.([0-9a-fA-F-]{36})$");

    /** A cursor in plain text: rank, seconds and nanoseconds of the case's creation, case id. No value, nothing secret. */
    static String encode(Cursor cursor) {
        return cursor.rank() + "." + cursor.createdAt().getEpochSecond() + "." + cursor.createdAt().getNano() + "."
                + cursor.packageId();
    }

    /** Anything that is not a cursor this service wrote is refused (fail closed), never read as "from the start". */
    static Cursor decode(String text) {
        Matcher m = CURSOR.matcher(text.trim());
        if (!m.matches()) throw new ValidationException("The review list's place is not valid.");
        try {
            return new Cursor(Integer.parseInt(m.group(1)),
                    Instant.ofEpochSecond(Long.parseLong(m.group(2)), Long.parseLong(m.group(3))),
                    UUID.fromString(m.group(4)));
        } catch (RuntimeException invalid) {
            throw new ValidationException("The review list's place is not valid.");
        }
    }
}
