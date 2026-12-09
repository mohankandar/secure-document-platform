package com.securedoc.platform.api.config;

import com.securedoc.platform.application.processing.service.ReadingBusyWait;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0297: the busy-wait switch and delays as the app reads them at start-up; a wrong value stops the start. */
class Task0297ReadingBusyWaitSettingTest {

    @Test
    void onByDefaultWithTheDefaultDelays() {
        ReadingBusyWait busy = ApplicationServiceConfig.readingBusyWait(new MockEnvironment());
        assertTrue(busy.enabled());
        assertEquals(5, busy.delays().size());
        assertEquals(Duration.ofSeconds(30), busy.delays().get(0));
    }

    @Test
    void offRestoresTheBehaviourBefore0297() {
        ReadingBusyWait busy = ApplicationServiceConfig.readingBusyWait(
                new MockEnvironment().withProperty("securedoc.reading.busy-wait.enabled", "false"));
        assertFalse(busy.enabled());
    }

    @Test
    void theDelaysCanBeSet() {
        ReadingBusyWait busy = ApplicationServiceConfig.readingBusyWait(
                new MockEnvironment().withProperty("securedoc.reading.busy-wait.delays", "10s,1m"));
        assertEquals(List.of(Duration.ofSeconds(10), Duration.ofMinutes(1)), busy.delays());
    }

    @Test
    void aWrongValueStopsTheStart() {
        assertThrows(IllegalStateException.class, () -> ApplicationServiceConfig.readingBusyWait(
                new MockEnvironment().withProperty("securedoc.reading.busy-wait.enabled", "yes")));
        assertThrows(IllegalStateException.class, () -> ApplicationServiceConfig.readingBusyWait(
                new MockEnvironment().withProperty("securedoc.reading.busy-wait.delays", "soon")));
        assertThrows(IllegalStateException.class, () -> ApplicationServiceConfig.readingBusyWait(
                new MockEnvironment().withProperty("securedoc.reading.busy-wait.delays", "")));
    }
}
