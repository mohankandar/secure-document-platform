package com.securedoc.platform.application.find;

import com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand;
import com.securedoc.platform.application.port.in.DetectSensitiveDataUseCase;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.domain.business.RedactionStyle;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.find.FindResult;
import com.securedoc.platform.domain.find.FindResult.Outcome;
import com.securedoc.platform.domain.find.FindResult.Source;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.kinds.KindsList;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Find, as one call: {@code run(document)} searches the document with the entity's kinds and answers with a
 * {@link FindResult}, every value seen and what became of it, never a value. Today's search does the work
 * ({@link DetectSensitiveDataUseCase}, unchanged: its findings are saved as before); while it runs, {@link FindLog}
 * records the values the readers left visible. The covered values and those for a person come from the saved
 * findings, so each is counted once, as the search decided it. Kinds that are off never appear, whatever a reader
 * weighed.
 */
public final class CheckOne {

    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,59}");
    private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9.+\\-_:]{0,79}");

    private final DetectSensitiveDataUseCase detect;
    private final FindingRepository findings;
    private final TenantRedactionPolicyRepository policies;

    public CheckOne(DetectSensitiveDataUseCase detect, FindingRepository findings,
                    TenantRedactionPolicyRepository policies) {
        this.detect = Objects.requireNonNull(detect);
        this.findings = Objects.requireNonNull(findings);
        this.policies = Objects.requireNonNull(policies);
    }

    public FindResult run(DetectSensitiveDataCommand document) {
        Objects.requireNonNull(document, "document");
        TenantRedactionPolicy policy = policies.findByTenantId(document.tenantId())
                .orElseGet(() -> TenantRedactionPolicy.defaults(document.tenantId()));
        Set<EntityType> kinds = policy.enabledEntityTypes();
        List<FindResult.Seen> seen = new ArrayList<>();
        try (FindLog.Scope scope = FindLog.open()) {
            detect.execute(document);
            scope.seen().stream().filter(s -> kinds.contains(s.kind())).forEach(seen::add);
        }
        Map<String, java.util.Set<String>> versions = new java.util.TreeMap<>();
        for (Finding f : findings.findByDocumentIdAndTenantId(document.documentId(), document.tenantId())) {
            // Covered without a person (CONFIRMED), or waiting for one (DETECTED); a person's own later word is not Find's.
            if (f.status() != FindingStatus.CONFIRMED && f.status() != FindingStatus.DETECTED) continue;
            if (f.entityType() != EntityType.UNREAD_PAGE && !kinds.contains(f.entityType())) continue;
            seen.add(seenOf(f));
            versionOf(f, versions);
        }
        Map<String, String> one = new java.util.TreeMap<>();
        versions.forEach((name, all) -> {
            if (all.size() == 1) one.put(name, all.iterator().next());
        });
        return new FindResult(document.documentId(), KindsList.builtIn().version(), one, seen);
    }

    /**
     * The versions that exist today: each saved finding's detector and its version, up to the first ';' (the marks
     * after it say how the finding was weighed, not which engine). A detector seen with two versions in one run is left
     * out rather than one of them picked; so is a name or version that is not a plain code.
     */
    private static void versionOf(Finding f, Map<String, java.util.Set<String>> versions) {
        if (f.detectorSource() == null || f.detectorSource().detectorName() == null) return;
        String name = f.detectorSource().detectorName().toUpperCase(java.util.Locale.ROOT).replace('-', '_');
        String version = f.detectorSource().version();
        if (version == null) return;
        int marks = version.indexOf(';');
        if (marks >= 0) version = version.substring(0, marks);
        if (!CODE.matcher(name).matches() || !VERSION.matcher(version).matches()) return;
        versions.computeIfAbsent(name, n -> new java.util.TreeSet<>()).add(version);
    }

    private static FindResult.Seen seenOf(Finding f) {
        FindingPlacement placement = f.placement();
        boolean person = f.entityType() == EntityType.UNREAD_PAGE || f.status() == FindingStatus.DETECTED;
        // A reason that is not a code is left out (PERSON allows none) rather than read as a rule's drop.
        String reason = placement == null || placement.reason() == null
                || !CODE.matcher(placement.reason()).matches() ? null : placement.reason();
        return new FindResult.Seen(f.location().pageNumber(), f.entityType(),
                f.location().hasBoundingBox() ? f.location().boundingBox() : null,
                person ? Outcome.PERSON : Outcome.COVER, person ? reason : null, sourceOf(placement),
                f.redactionStyle() == RedactionStyle.KEEP_LAST_FOUR);
    }

    private static Source sourceOf(FindingPlacement placement) {
        if (placement == null) return Source.RULE;
        if (placement.method() == FindingPlacement.Method.AI_MODEL) {
            return placement.reader() == FindingPlacement.Reader.VISION ? Source.VISION : Source.AI_TEXT;
        }
        return switch (placement.reader()) {
            case VISION -> Source.VISION;
            case OCR -> Source.OCR;
            default -> Source.RULE;
        };
    }
}
