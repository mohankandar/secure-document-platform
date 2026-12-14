package com.securedoc.platform.application.reading;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0263 part 2 (owner 6 Dec 18:43, internal only): a step's page readings counted for the document's reading. Only
 * the step's own reading counts; a standard re-read nested in a Python step (the safety net) does not make it MIXED.
 */
class Task0263ReadingTallyTest {

    private static ReadingScope.Tally count(ReadingEngine engine, Runnable work) {
        AtomicReference<ReadingScope.Tally> got = new AtomicReference<>();
        ReadingScope.counting(engine, () -> {
            work.run();
            return null;
        }, got::set);
        return got.get();
    }

    @Test
    void aPythonStepCountsServiceReadsAndFallbacks() {
        ReadingScope.Tally t = count(ReadingEngine.PYTHON, () -> {
            ReadingScope.readByService();
            ReadingScope.readByService();
            ReadingScope.fellBack();
        });
        assertEquals(new ReadingScope.Tally(2, 0, 1), t);
        assertEquals("MIXED", t.reading());
        assertEquals("PYTHON", new ReadingScope.Tally(3, 0, 0).reading());
        assertEquals("STANDARD", new ReadingScope.Tally(0, 0, 4).reading(), "every page fell back");
    }

    @Test
    void aStandardReReadNestedInAPythonStepIsNotCounted() {
        ReadingScope.Tally t = count(ReadingEngine.PYTHON, () -> {
            ReadingScope.readByService();
            ReadingScope.standard(() -> {
                ReadingScope.readStandard();
                ReadingScope.readByService();
                ReadingScope.fellBack();
                return null;
            });
        });
        assertEquals(new ReadingScope.Tally(1, 0, 0), t);
        assertEquals("PYTHON", t.reading());
    }

    @Test
    void aStandardStepCountsItsStandardReads() {
        ReadingScope.Tally t = count(ReadingEngine.STANDARD, () -> {
            ReadingScope.readStandard();
            ReadingScope.readStandard();
        });
        assertEquals(new ReadingScope.Tally(0, 2, 0), t);
        assertEquals("STANDARD", t.reading());
    }

    @Test
    void outsideAStepNothingIsCountedAndAFailedStepStillGivesItsTally() {
        ReadingScope.readByService();
        ReadingScope.fellBack();
        ReadingScope.readStandard();
        assertSame(ReadingEngine.STANDARD, ReadingScope.current());
        assertTrue(count(ReadingEngine.PYTHON, () -> { }).none());
        assertEquals("", ReadingScope.Tally.NONE.reading());

        AtomicReference<ReadingScope.Tally> got = new AtomicReference<>();
        assertThrows(IllegalStateException.class, () -> ReadingScope.counting(ReadingEngine.PYTHON, () -> {
            ReadingScope.fellBack();
            throw new IllegalStateException("step failed");
        }, got::set));
        assertEquals(new ReadingScope.Tally(0, 0, 1), got.get());
        assertSame(ReadingEngine.STANDARD, ReadingScope.current(), "the thread's reading is put back");
    }
}
