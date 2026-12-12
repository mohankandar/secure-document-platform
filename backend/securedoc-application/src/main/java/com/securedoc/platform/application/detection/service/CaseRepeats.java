package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.FindingRepository;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.finding.CandidateEvidence;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.TenantId;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Task 0318 fix (design chat 10 Dec 01:05): the evidence record's {@code rep} slot, filled at the case gate, where every
 * document of the case has been searched. Recorded only: it decides nothing.
 *
 * <ul>
 *   <li>{@code PROVEN_ELSEWHERE}: the same value is another finding of the same kind in the case that was covered
 *       without a person (confirmed or redacted);</li>
 *   <li>{@code CONFLICTS}: the same value is a finding of another kind in the case;</li>
 *   <li>{@code NONE}: no other finding of the case has the same value;</li>
 *   <li>{@code UNKNOWN} (left as it is): the finding's value has no fingerprint (found on the page picture, no keys).</li>
 * </ul>
 *
 * <p>Values are compared by the keyed fingerprint detection gives each text finding ({@link #fingerprint}, the same
 * keys and the same erasure as task 0313's); the value itself is never kept, logged or compared. Fingerprints made with
 * two key versions in one case cannot be compared, so then nothing is filled (fail closed).
 */
public final class CaseRepeats {

    private final FindingRepository findings;

    public CaseRepeats(FindingRepository findings) {
        this.findings = Objects.requireNonNull(findings, "findings");
    }

    /**
     * The keyed fingerprint of the letters and digits at {@code [start, end)} of the page's text (case and separators
     * ignored, so "A12-345" and "a12 345" match); null on any failure. For an SSN or ITIN it is the same as task 0313's.
     */
    static String fingerprint(CaseBusinessNumbers.Fingerprints fingerprints, TenantId tenant, String pageText,
                              int start, int end) {
        if (fingerprints == null || tenant == null || pageText == null) return null;
        if (start < 0 || end > pageText.length() || start >= end) return null;
        StringBuilder value = new StringBuilder();
        for (int i = start; i < end; i++) {
            char c = pageText.charAt(i);
            if (Character.isLetterOrDigit(c)) value.append(Character.toUpperCase(c));
        }
        if (value.isEmpty()) return null;
        try {
            String fp = fingerprints.of(tenant, value.toString());
            return fp == null || fp.isBlank() ? null : fp;
        } catch (RuntimeException failed) {
            return null;
        }
    }

    /** Fills {@code rep} on every finding of the case that has a record; returns how many records changed. */
    public int mark(TenantId tenant, List<Document> documents) {
        List<Finding> all = new ArrayList<>();
        for (Document document : documents) all.addAll(findings.findByDocumentIdAndTenantId(document.id(), tenant));
        List<Finding> live = all.stream().filter(f -> f.status() != FindingStatus.DISMISSED).toList();
        Map<String, List<Finding>> byValue = new HashMap<>();
        Set<Integer> versions = new HashSet<>();
        for (Finding f : live) {
            String fp = plain(f.valueFingerprint());
            if (fp == null) continue;
            Integer version = CaseBusinessNumbers.keyVersion(fp);
            // Fail closed: a fingerprint that cannot be read fills nothing.
            if (version == null) return 0;
            versions.add(version);
            byValue.computeIfAbsent(fp, k -> new ArrayList<>()).add(f);
        }
        // Fail closed: the same value under two key versions (a key changed during the case) would not match.
        if (versions.size() > 1) return 0;
        int changed = 0;
        for (Finding f : live) {
            CandidateEvidence e = f.evidence();
            String fp = plain(f.valueFingerprint());
            if (e == null || fp == null) continue;
            CandidateEvidence.Repeats rep = repeats(f, byValue.getOrDefault(fp, List.of()));
            if (rep == e.repeats()) continue;
            f.applyEvidence(e.withRepeats(rep));
            findings.save(f);
            changed++;
        }
        return changed;
    }

    static CandidateEvidence.Repeats repeats(Finding f, List<Finding> sameValue) {
        boolean proven = false;
        for (Finding other : sameValue) {
            if (other.id().equals(f.id())) continue;
            if (other.entityType() != f.entityType()) return CandidateEvidence.Repeats.CONFLICTS;
            if (other.status() == FindingStatus.CONFIRMED || other.status() == FindingStatus.REDACTED) proven = true;
        }
        return proven ? CandidateEvidence.Repeats.PROVEN_ELSEWHERE : CandidateEvidence.Repeats.NONE;
    }

    /** A fingerprint without task 0313's business-hold marker; null for none. */
    private static String plain(String fp) {
        if (fp == null) return null;
        return fp.startsWith(CaseBusinessNumbers.BUSINESS) ? fp.substring(CaseBusinessNumbers.BUSINESS.length()) : fp;
    }
}
