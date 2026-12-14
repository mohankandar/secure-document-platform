package com.securedoc.platform.application.review.service;

import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.ReviewCaseQueue;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.pipeline.PipelinePriority;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0186 (0158): Review's case list, 50 a page, walked by a cursor that only this service writes. */
class ReviewCasesServiceTest {

    private static final TenantId TENANT = TenantId.generate();
    private static final Instant BASE = Instant.parse("2026-01-01T08:00:00.123456Z");

    @Test
    void walksEveryCaseOnceInPagesOf50() {
        List<ReviewCaseQueue.ReviewCase> all = new ArrayList<>();
        for (int i = 0; i < 123; i++) {
            all.add(new ReviewCaseQueue.ReviewCase(PackageId.of(UUID.randomUUID()),
                    i % 7 == 0 ? PipelinePriority.URGENT : PipelinePriority.NORMAL, BASE.plusSeconds(i % 5), i, false));
        }
        ReviewCasesService service = new ReviewCasesService(new InMemoryQueue(all));

        List<PackageId> seen = new ArrayList<>();
        List<Integer> sizes = new ArrayList<>();
        String cursor = null;
        do {
            ReviewCasesService.ReviewCasesPage page = service.list(TENANT, cursor);
            sizes.add(page.cases().size());
            page.cases().forEach(c -> seen.add(c.packageId()));
            assertEquals(123, page.totals().cases());
            cursor = page.next().orElse(null);
        } while (cursor != null);

        assertEquals(List.of(50, 50, 23), sizes);
        assertEquals(all.stream().sorted(InMemoryQueue.ORDER).map(ReviewCaseQueue.ReviewCase::packageId).toList(), seen,
                "every case once, Urgent first, then the oldest");
    }

    @Test
    void exactlyFiftyCasesHaveNoNextPage() {
        List<ReviewCaseQueue.ReviewCase> all = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            all.add(new ReviewCaseQueue.ReviewCase(PackageId.of(UUID.randomUUID()), PipelinePriority.NORMAL,
                    BASE.plusSeconds(i), 1, false));
        }
        assertTrue(new ReviewCasesService(new InMemoryQueue(all)).list(TENANT, "").next().isEmpty());
    }

    @Test
    void theCursorKeepsTheTimeToTheNanosecond() {
        var cursor = new ReviewCaseQueue.Cursor(3, Instant.parse("1969-12-31T23:59:59.000000001Z"), UUID.randomUUID());
        assertEquals(cursor, ReviewCasesService.decode(ReviewCasesService.encode(cursor)));
    }

    @Test
    void aCursorThisServiceDidNotWriteIsRefused() {
        String id = UUID.randomUUID().toString();
        for (String bad : List.of("x", "0.1.0." + id, "2.1.0", "2.abc.0." + id, "2.1.1234567890." + id,
                "2.1.0." + id + ";drop", "10.1.0." + id, "2.1.0.zzzzzzzz-zzzz-zzzz-zzzz-zzzzzzzzzzzz")) {
            ValidationException refused = assertThrows(ValidationException.class,
                    () -> new ReviewCasesService(new InMemoryQueue(List.of())).list(TENANT, bad), bad);
            assertEquals("The review list's place is not valid.", refused.getMessage());
        }
    }

    /** The queue's contract, in memory: the Review order and "after the cursor". */
    private record InMemoryQueue(List<ReviewCaseQueue.ReviewCase> cases) implements ReviewCaseQueue {
        static final Comparator<ReviewCase> ORDER = Comparator.<ReviewCase>comparingInt(c -> c.priority().rank())
                .thenComparing(ReviewCase::createdAt).thenComparing(c -> c.packageId().value());

        @Override
        public List<ReviewCase> page(TenantId tenantId, Optional<Cursor> after, int limit) {
            return cases.stream().sorted(ORDER)
                    .filter(c -> after.isEmpty() || compare(c.cursor(), after.get()) > 0)
                    .limit(limit).toList();
        }

        private static int compare(Cursor a, Cursor b) {
            return Comparator.comparingInt(Cursor::rank).thenComparing(Cursor::createdAt)
                    .thenComparing(Cursor::packageId).compare(a, b);
        }

        @Override
        public Totals totals(TenantId tenantId) {
            return new Totals(cases.size(), cases.stream().mapToInt(ReviewCase::openFindings).sum(),
                    (int) cases.stream().filter(ReviewCase::fieldCheckHeld).count());
        }

        @Override
        public Map<PackageId, Integer> openFindings(TenantId tenantId, Collection<PackageId> packageIds) {
            return Map.of();
        }
    }
}
