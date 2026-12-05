package com.securedoc.platform.application.processing.service;

import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.domain.business.ReadingEngine;
import com.securedoc.platform.domain.pipeline.PipelineStage;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Task 0218: which reading each staged step uses, and the thread's reading scope. */
class Task0218ReadingScopeTest {

    @Test
    void theEntitysChoiceForTheStepsThatFindValues_standardForTheRest() {
        for (PipelineStage stage : PipelineStage.values()) {
            boolean finds = stage == PipelineStage.TEXT || stage == PipelineStage.FIND || stage == PipelineStage.VISION;
            assertEquals(finds ? ReadingEngine.PYTHON : ReadingEngine.STANDARD,
                    StagedProcessingService.readingFor(stage, () -> ReadingEngine.PYTHON), stage.name());
        }
    }

    @Test
    void aChoiceThatCantBeReadIsStandard() {
        assertEquals(ReadingEngine.STANDARD, StagedProcessingService.readingFor(PipelineStage.TEXT, () -> null));
        assertEquals(ReadingEngine.STANDARD, StagedProcessingService.readingFor(PipelineStage.FIND, () -> {
            throw new IllegalStateException("database down");
        }));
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
