package com.securedoc.platform.domain.finding;

import com.securedoc.platform.domain.finding.CandidateEvidence.Ai;
import com.securedoc.platform.domain.finding.CandidateEvidence.Layout;
import com.securedoc.platform.domain.finding.CandidateEvidence.Proof;
import com.securedoc.platform.domain.finding.CandidateEvidence.Reader;
import com.securedoc.platform.domain.finding.CandidateEvidence.Repeats;
import com.securedoc.platform.domain.finding.CandidateEvidence.Shape;
import com.securedoc.platform.domain.finding.CandidateEvidence.WordsAgainst;
import com.securedoc.platform.domain.finding.CandidateEvidence.WordsFor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0318: the evidence record's stored form: names and numbers only, read back exactly, anything else refused. */
class Task0318CandidateEvidenceTest {

    private static final CandidateEvidence FULL = CandidateEvidence.UNKNOWN
            .withShape(Shape.MATCHED).withProof(Proof.PASSED, "luhn").withWordsFor(WordsFor.OWN)
            .withWordsAgainst(WordsAgainst.NONE).withLayout(Layout.CELL).withReading(Reader.OCR, 0.934)
            .withRepeats(Repeats.PROVEN_ELSEWHERE).withAi(Ai.AGREED);

    @Test
    void itIsWrittenAndReadBackExactly() {
        String stored = FULL.encode();
        assertEquals("e1;shape=MATCHED;proof=PASSED:luhn;for=OWN;against=NONE;layout=CELL;read=OCR:0.93;"
                + "rep=PROVEN_ELSEWHERE;ai=AGREED", stored);
        assertEquals(FULL, CandidateEvidence.decode(stored));
        assertTrue(stored.length() <= CandidateEvidence.MAX_LENGTH);
        CandidateEvidence withLabeller = new CandidateEvidence(Shape.NONE, Proof.NO_PROOF, null, WordsFor.NONE,
                WordsAgainst.OTHER_LABEL, Layout.TEXT, Reader.VISION, null, 0.5, Repeats.NONE, Ai.NOT_ASKED);
        assertEquals(withLabeller, CandidateEvidence.decode(withLabeller.encode()));
    }

    @Test
    void nothingKnownIsUnknownNeverGuessed() {
        assertEquals("e1;shape=UNKNOWN;proof=UNKNOWN;for=UNKNOWN;against=UNKNOWN;layout=UNKNOWN;read=UNKNOWN;"
                + "rep=UNKNOWN;ai=UNKNOWN", CandidateEvidence.UNKNOWN.encode());
        assertNull(CandidateEvidence.decode(null), "saved before 0318: not recorded");
        assertNull(CandidateEvidence.decode(""));
    }

    @Test
    void anotherVersionOrAnUnknownFieldOrValueIsRefused() {
        String ok = FULL.encode();
        assertThrows(IllegalArgumentException.class, () -> CandidateEvidence.decode(ok.replace("e1;", "e2;")));
        assertThrows(IllegalArgumentException.class, () -> CandidateEvidence.decode(ok + ";whose=PERSON"));
        assertThrows(IllegalArgumentException.class, () -> CandidateEvidence.decode(ok.replace("CELL", "MARGIN")));
        assertThrows(IllegalArgumentException.class, () -> CandidateEvidence.decode(ok.replace(";ai=AGREED", "")));
        assertThrows(IllegalArgumentException.class, () -> CandidateEvidence.decode(ok + ";ai=AGREED"));
        assertThrows(IllegalArgumentException.class, () -> CandidateEvidence.decode(ok.replace("0.93", "x")));
        assertThrows(IllegalArgumentException.class, () -> CandidateEvidence.decode(ok.replace("0.93", "1.50")));
    }

    @Test
    void noValueCanEnterIt() {
        assertThrows(IllegalArgumentException.class, () -> FULL.withProof(Proof.PASSED, "287-65-4321"),
                "a check's name only");
        assertThrows(IllegalArgumentException.class, () -> FULL.withProof(Proof.PASSED, "Luhn"));
    }
}
