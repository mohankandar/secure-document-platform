package com.securedoc.platform.application.redact;

import com.securedoc.platform.application.exception.TechnicalDependency;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.in.RedactDocumentUseCase;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.redaction.command.RedactDocumentCommand;
import com.securedoc.platform.application.redaction.result.RedactDocumentResult;
import com.securedoc.platform.domain.find.FindResult;
import com.securedoc.platform.domain.find.FindResult.Outcome;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Redact: covers what Find said to cover, for one document of a case, from its {@link FindResult}. Today it wraps the
 * redaction service unchanged (its covers, the final check and the proof checks run as before) and adds one check in
 * front: every value Find covered still has its cover. A Find cover with no finding left to cover it stops the document
 * before anything is built (fail closed: the case is held, nothing is sent). More covers than Find's are allowed: the
 * final check and a person may add some.
 */
public final class Redactor {

    /** A finding that still covers its value: proposed, done, or taken off by a person's own decision. */
    private static final Set<FindingStatus> STILL_DECIDED = Set.of(FindingStatus.CONFIRMED, FindingStatus.REDACTED,
            FindingStatus.OVERRIDDEN);

    private final RedactDocumentUseCase redact;
    private final FindingRepository findings;

    public Redactor(RedactDocumentUseCase redact, FindingRepository findings) {
        this.redact = Objects.requireNonNull(redact);
        this.findings = Objects.requireNonNull(findings);
    }

    /** The document redacted as today, once Find's covers are all accounted for. */
    public RedactDocumentResult redact(RedactDocumentCommand caseDocument, FindResult found) {
        accountedFor(caseDocument, found);
        return redact.execute(caseDocument);
    }

    /** The checks before a person's review (on a trial file, nothing kept), once Find's covers are accounted for. */
    public boolean checkBeforeReview(RedactDocumentCommand caseDocument, FindResult found) {
        accountedFor(caseDocument, found);
        return redact.checkBeforeReview(caseDocument);
    }

    private void accountedFor(RedactDocumentCommand caseDocument, FindResult found) {
        Objects.requireNonNull(caseDocument, "caseDocument");
        Objects.requireNonNull(found, "found");
        if (!found.document().equals(caseDocument.documentId())) {
            throw new IllegalArgumentException("The FindResult is another document's");
        }
        Map<String, Integer> missing = missing(found,
                findings.findByDocumentIdAndTenantId(caseDocument.documentId(), caseDocument.tenantId()));
        if (!missing.isEmpty()) {
            // Kinds and pages only: never a value.
            throw new TechnicalDependencyException(TechnicalDependency.REDACTION,
                    TechnicalFailureCode.REDACTION_TARGETS_NOT_APPLIED, false,
                    "A value Find covered has no cover: " + missing);
        }
    }

    /**
     * Find's covers with no finding left to cover them, counted by "kind page N". A cover is matched by its kind, page
     * and box first; one still unmatched is then taken by a finding of its kind and page whose box a person placed
     * (a person may move a cover, and the moved cover is theirs).
     */
    static Map<String, Integer> missing(FindResult found, List<Finding> saved) {
        List<Finding> pool = new ArrayList<>(saved.stream().filter(f -> STILL_DECIDED.contains(f.status())).toList());
        List<FindResult.Seen> unmatched = new ArrayList<>();
        for (FindResult.Seen seen : found.seen()) {
            if (seen.outcome() != Outcome.COVER) continue;
            Finding match = pool.stream().filter(f -> covers(f, seen)).findFirst().orElse(null);
            if (match != null) pool.remove(match);
            else unmatched.add(seen);
        }
        Map<String, Integer> missing = new TreeMap<>();
        for (FindResult.Seen seen : unmatched) {
            Finding moved = pool.stream().filter(f -> placedByAPerson(f) && f.entityType() == seen.kind()
                    && f.location().pageNumber() == seen.page()).findFirst().orElse(null);
            if (moved != null) pool.remove(moved);
            else missing.merge(seen.kind().name() + " page " + seen.page(), 1, Integer::sum);
        }
        return missing;
    }

    private static boolean placedByAPerson(Finding f) {
        return f.placement() != null && f.placement().placedBy() != null;
    }

    private static boolean covers(Finding f, FindResult.Seen seen) {
        if (f.entityType() != seen.kind() || f.location().pageNumber() != seen.page()) return false;
        if (seen.box() == null) return true;
        return f.location().hasBoundingBox() && seen.box().equals(f.location().boundingBox());
    }
}
