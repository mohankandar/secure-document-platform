package com.securedoc.platform.application.processing.service;

import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Task 0218: which reading each staged step uses (the platform setting), and the thread's reading scope. */
class Task0218ReadingScopeTest {

    @Test
    void thePlatformsReadingForTheStepsThatFindValues_standardForTheRest() {
        for (PipelineStage stage : PipelineStage.values()) {
            // Task 0336 (design chat 13 Dec 10:18): the clerk reads with the search's reading, one reader for both.
            boolean finds = stage == PipelineStage.TEXT || stage == PipelineStage.FIND || stage == PipelineStage.VISION
                    || stage == PipelineStage.CLERK;
            assertEquals(finds ? ReadingEngine.PYTHON : ReadingEngine.STANDARD,
                    StagedProcessingService.readingFor(stage, ReadingEngine.PYTHON), stage.name());
            assertEquals(ReadingEngine.STANDARD, StagedProcessingService.readingFor(stage, ReadingEngine.STANDARD));
        }
    }

    @Test
    void theSettingTakesOnlyTheTwoNames_blankIsStandard() {
        assertEquals(ReadingEngine.PYTHON, ReadingEngine.of(" python "));
        assertEquals(ReadingEngine.STANDARD, ReadingEngine.of(null));
        assertEquals(ReadingEngine.STANDARD, ReadingEngine.of(""));
        assertThrows(IllegalArgumentException.class, () -> ReadingEngine.of("PADDLE"));
    }

    @Test
    void standardOutsideAScope_andTheSafetyNetIsStandardInsideAPythonOne() {
        assertEquals(ReadingEngine.STANDARD, ReadingScope.current());
        AtomicReference<ReadingEngine> inside = new AtomicReference<>();
        AtomicReference<ReadingEngine> net = new AtomicReference<>();
        AtomicReference<ReadingEngine> after = new AtomicReference<>();
        ReadingScope.using(ReadingEngine.PYTHON, () -> {
            inside.set(ReadingScope.current());
            ReadingScope.standard(() -> net.getAndSet(ReadingScope.current()));
            after.set(ReadingScope.current());
            return null;
        });
        assertEquals(ReadingEngine.PYTHON, inside.get());
        assertEquals(ReadingEngine.STANDARD, net.get());
        assertEquals(ReadingEngine.PYTHON, after.get(), "the scope comes back after the safety net's reading");
        assertEquals(ReadingEngine.STANDARD, ReadingScope.current(), "nothing is left on the thread");
    }

    @Test
    void aFailingStepLeavesNothingOnTheThread() {
        assertThrows(IllegalStateException.class, () -> ReadingScope.using(ReadingEngine.PYTHON, () -> {
            throw new IllegalStateException("step failed");
        }));
        assertEquals(ReadingEngine.STANDARD, ReadingScope.current());
    }
}
