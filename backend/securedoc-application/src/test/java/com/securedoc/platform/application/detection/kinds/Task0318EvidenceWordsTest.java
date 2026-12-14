package com.securedoc.platform.application.detection.kinds;

import com.securedoc.platform.domain.finding.CandidateEvidence;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Task 0318: the reason sentence says what the record holds, in order, and nothing it does not know. */
class Task0318EvidenceWordsTest {

    @Test
    void aFullRecordReadsAsOneSentence() {
        CandidateEvidence e = CandidateEvidence.UNKNOWN.withWordsFor(CandidateEvidence.WordsFor.OWN)
                .withProof(CandidateEvidence.Proof.PASSED, "ssn-rules").withShape(CandidateEvidence.Shape.MATCHED)
                .withReading(CandidateEvidence.Reader.OCR, 0.93).withRepeats(CandidateEvidence.Repeats.PROVEN_ELSEWHERE)
                .withAi(CandidateEvidence.Ai.AGREED);
        assertEquals("its own SSN label, a valid SSN (ssn-rules), read by OCR (93% sure), the same number proven"
                + " elsewhere in the case, the AI found it too", EvidenceWords.because("SSN", e));
    }

    @Test
    void unknownSaysNothingAndNoRecordSaysSo() {
        assertEquals("no evidence recorded", EvidenceWords.because("SSN", CandidateEvidence.UNKNOWN));
        assertEquals("no evidence recorded", EvidenceWords.because("SSN", null));
    }

    @Test
    void wordsAgainstAndAFailedCheckAreSaid() {
        CandidateEvidence e = CandidateEvidence.UNKNOWN.withWordsFor(CandidateEvidence.WordsFor.NONE)
                .withProof(CandidateEvidence.Proof.FAILED, "luhn")
                .withWordsAgainst(CandidateEvidence.WordsAgainst.OTHER_LABEL);
        assertEquals("no label, its check failed (luhn), but a business reference label beside it",
                EvidenceWords.because("Card number", e));
    }
}
