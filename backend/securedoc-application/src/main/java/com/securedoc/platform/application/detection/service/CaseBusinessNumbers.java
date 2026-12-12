package com.securedoc.platform.application.detection.service;

import com.documentplatform.crypto.fingerprint.Fingerprinter;
import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.TenantId;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Task 0313 (a), across the case: an SSN or ITIN held only because the label printed beside it is a business's own
 * number (a business hold, {@link BusinessLabelHolds}) is let go at the case gate, before any redaction, when the same
 * digits are no other SSN or ITIN finding anywhere in the case.
 *
 * <p>Detection gives each SSN or ITIN finding a keyed fingerprint of its digits ({@link Fingerprints}); a business
 * hold's carries the marker {@link #BUSINESS}. Fingerprints made with two key versions in one case cannot be compared, so
 * then nothing is let go. The fingerprint is used here only: never logged, exported, shown or put in the record, and
 * erased with the case's files. A missing or unreadable fingerprint on any SSN or ITIN of the case that is not dismissed
 * keeps every hold of the case (fail closed).
 */
public final class CaseBusinessNumbers {

    /** The kinds a business's own number can be mistaken for. */
    public static final Set<EntityType> KINDS = Set.of(EntityType.SSN, EntityType.ITIN);

    /** Marks a business hold's fingerprint. */
    static final String BUSINESS = "B:";

    /** Why the finding was let go, in its evidence history. */
    static final String REASON = "Let go at the case gate: a business's own number, and no other SSN or ITIN in the case";

    /** A keyed fingerprint of a value's digits for one customer; null when it cannot be made. */
    @FunctionalInterface
    public interface Fingerprints {
        String of(TenantId tenant, String digits);
    }

    private final FindingRepository findings;

    public CaseBusinessNumbers(FindingRepository findings) {
        this.findings = Objects.requireNonNull(findings, "findings");
    }

    /**
     * The fingerprint of the digits at {@code [start, end)} of the page's text, marked when the finding is a business
     * hold; null on any failure (no digits, offsets outside the text, no fingerprint), which keeps the hold.
     */
    static String fingerprint(Fingerprints fingerprints, TenantId tenant, String pageText, int start, int end,
                              boolean business) {
        if (fingerprints == null || tenant == null || pageText == null) return null;
        if (start < 0 || end > pageText.length() || start >= end) return null;
        StringBuilder digits = new StringBuilder();
        for (int i = start; i < end; i++) {
            char c = pageText.charAt(i);
            if (c >= '0' && c <= '9') digits.append(c);
        }
        if (digits.isEmpty()) return null;
        String fp;
        try {
            fp = fingerprints.of(tenant, digits.toString());
        } catch (RuntimeException failed) {
            return null;
        }
        if (fp == null || fp.isBlank()) return null;
        return business ? BUSINESS + fp : fp;
    }

    /** The key version a fingerprint was made with; null when it cannot be read. */
    static Integer keyVersion(String fingerprint) {
        try {
            return Fingerprinter.Fingerprint.parse(fingerprint).version();
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    /**
     * Lets go of the case's business holds whose digits are no other SSN or ITIN finding of the case. Only findings
     * still waiting for a person (DETECTED) are touched; running it again changes nothing. Returns how many it let go.
     */
    public int letGo(TenantId tenant, List<Document> documents) {
        List<Finding> all = new ArrayList<>();
        for (Document document : documents) all.addAll(findings.findByDocumentIdAndTenantId(document.id(), tenant));
        Set<String> others = new HashSet<>();
        Set<Integer> versions = new HashSet<>();
        for (Finding finding : all) {
            String fp = finding.valueFingerprint();
            if (!KINDS.contains(finding.entityType()) || finding.status() == FindingStatus.DISMISSED) continue;
            // Fail closed: an SSN or ITIN whose digits are not known (found in the page picture, or no fingerprint made)
            // may be any business hold's digits, so every hold of the case is kept.
            if (fp == null) return 0;
            String plain = fp.startsWith(BUSINESS) ? fp.substring(BUSINESS.length()) : fp;
            Integer version = keyVersion(plain);
            // Fail closed: a fingerprint that cannot be read keeps every hold of the case.
            if (version == null) return 0;
            versions.add(version);
            if (!fp.startsWith(BUSINESS)) others.add(fp);
        }
        // Fail closed: the same digits under two key versions (a key changed during the case) would not match.
        if (versions.size() > 1) return 0;
        int letGo = 0;
        for (Finding finding : all) {
            String fp = finding.valueFingerprint();
            if (finding.status() != FindingStatus.DETECTED || fp == null || !fp.startsWith(BUSINESS)
                    || !KINDS.contains(finding.entityType())) continue;
            String digits = fp.substring(BUSINESS.length());
            if (digits.isEmpty() || others.contains(digits)) continue;
            finding.dismiss(Finding.SYSTEM, REASON);
            if (findings.saveDecisionIfPending(finding)) letGo++;
        }
        return letGo;
    }
}
