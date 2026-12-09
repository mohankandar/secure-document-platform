package com.securedoc.platform.api;

import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0278: procrun's two calls (start, stop) on two threads of one Java process. */
class WindowsServiceTest {

    @BeforeEach
    @AfterEach
    void forgetTheSignal() {
        WindowsService.reset();
    }

    @Test
    void theModeIsReadFromTheArgumentsAndAnythingUnclearIsRefused() {
        assertEquals(WindowsService.Mode.NONE, WindowsService.mode(new String[0]));
        assertEquals(WindowsService.Mode.NONE, WindowsService.mode(null));
        assertEquals(WindowsService.Mode.NONE, WindowsService.mode(new String[] {"--activate-first-entity", "--server.port=0"}));
        assertEquals(WindowsService.Mode.START, WindowsService.mode(new String[] {"--server.port=8080", WindowsService.START}));
        assertEquals(WindowsService.Mode.STOP, WindowsService.mode(new String[] {WindowsService.STOP}));
        for (String[] unclear : new String[][] {{WindowsService.START, WindowsService.STOP}, {WindowsService.STOP, WindowsService.STOP},
                {"--lexavault.service=restart"}, {"--lexavault.service="}}) {
            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> WindowsService.mode(unclear));
            assertTrue(refused.getMessage().startsWith("SERVICE_MODE_UNKNOWN"));
        }
    }

    @Test
    void theStartWaitsUntilWindowsAsksForTheStopThenClosesTheAppGracefullyAndReturns() throws Exception {
        App app = new App();
        AtomicInteger exitCode = new AtomicInteger(-1);
        Thread start = new Thread(() -> WindowsService.start(app::start, exitCode::set), "procrun-start");
        start.start();

        assertTrue(app.started.await(10, TimeUnit.SECONDS));
        start.join(300);
        assertTrue(start.isAlive(), "the start call waits while the service runs (procrun's rule)");
        assertFalse(app.closed.get());

        Thread stop = new Thread(WindowsService::requestStop, "procrun-stop");
        stop.start();
        stop.join(2000);
        assertFalse(stop.isAlive(), "the stop call returns at once");

        start.join(10_000);
        assertFalse(start.isAlive(), "the start call returns once the app is closed");
        assertTrue(app.closed.get(), "the app was closed (its beans' stop ran)");
        assertEquals(-1, exitCode.get(), "a stop asked by Windows is no failure");
    }

    @Test
    void aStopThatComesWhileTheAppIsStillStartingIsKept() throws Exception {
        App app = new App();
        AtomicInteger exitCode = new AtomicInteger(-1);
        CountDownLatch letItStart = new CountDownLatch(1);
        Thread start = new Thread(() -> WindowsService.start(() -> {
            await(letItStart);
            return app.start();
        }, exitCode::set));
        start.start();
        WindowsService.requestStop();
        letItStart.countDown();

        start.join(10_000);
        assertFalse(start.isAlive());
        assertTrue(app.closed.get());
        assertEquals(-1, exitCode.get());
    }

    @Test
    void anAppThatEndsByItselfEndsTheProcessWithAFailureSoWindowsRestartsIt() throws Exception {
        App app = new App();
        AtomicInteger exitCode = new AtomicInteger(-1);
        Thread start = new Thread(() -> WindowsService.start(app::start, exitCode::set));
        start.start();
        assertTrue(app.started.await(10, TimeUnit.SECONDS));

        app.context.close();

        start.join(10_000);
        assertFalse(start.isAlive());
        assertEquals(1, exitCode.get());
    }

    @Test
    void aStartThatFailsEndsTheProcessWithAFailure() {
        AtomicInteger exitCode = new AtomicInteger(-1);
        WindowsService.start(() -> {
            throw new IllegalStateException("refused at start");
        }, exitCode::set);
        assertEquals(1, exitCode.get());
    }

    /**
     * Spring Boot's launcher loads the app's classes in a class loader of its own for each call, so the stop call's
     * class is not the start call's. The signal must still reach the start.
     */
    @Test
    void theStopReachesTheStartAcrossTwoClassLoaders() throws Exception {
        CountDownLatch signalOfThisLoader = WindowsService.signal();
        URL[] urls = {location(WindowsService.class), location(ConfigurableApplicationContext.class),
                location(org.springframework.core.env.Environment.class), location(DisposableBean.class)};
        try (URLClassLoader other = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            Class<?> otherClass = other.loadClass(WindowsService.class.getName());
            assertFalse(otherClass == WindowsService.class, "a second copy of the class, as the launcher makes");
            Method requestStop = otherClass.getMethod("requestStop");
            requestStop.invoke(null);
        }
        assertEquals(0, signalOfThisLoader.getCount());
    }

    @Test
    void withoutTheServiceArgumentsTheMainMethodIsUnchanged() throws Exception {
        // NONE goes straight to the app's own start, as before; checked through the mode, not by starting the app here.
        assertEquals(WindowsService.Mode.NONE, WindowsService.mode(new String[] {"--spring.profiles.active=local"}));
        assertFalse(System.getProperties().containsKey(WindowsService.STOP_SIGNAL), "nothing is set without the service");
    }

    private static URL location(Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** A small stand-in for the app: a context with one bean whose stop is recorded. */
    private static final class App {
        final CountDownLatch started = new CountDownLatch(1);
        final AtomicBoolean closed = new AtomicBoolean();
        GenericApplicationContext context;

        ConfigurableApplicationContext start() {
            context = new GenericApplicationContext();
            context.registerBean("work", DisposableBean.class, () -> () -> closed.set(true));
            context.refresh();
            started.countDown();
            return context;
        }
    }
}
