package com.securedoc.platform.api.config;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.GracefulShutdownResult;
import org.springframework.boot.web.server.Shutdown;
import org.springframework.boot.web.server.WebServer;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0275: how a server stops. Graceful (the default) lets the requests in progress finish, up to 30 s; immediate (task
 * 0056's choice) cuts them. Both positions, on a real embedded Tomcat as the app uses.
 */
class Task0275GracefulStopTest {

    private static StandardEnvironment environment(Map<String, Object> set) throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        List<PropertySource<?>> yml = new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml"));
        environment.getPropertySources().addLast(yml.getFirst());
        environment.getPropertySources().addFirst(new MapPropertySource("set", set));
        return environment;
    }

    private static Shutdown bound(Map<String, Object> set) throws IOException {
        return new Binder(ConfigurationPropertySources.get(environment(set)),
                new org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver(environment(set)))
                .bind("server.shutdown", Shutdown.class).get();
    }

    @Test
    void gracefulWithThirtySecondsIsTheDefault() throws IOException {
        assertEquals(Shutdown.GRACEFUL, bound(Map.of()));
        assertEquals("30s", environment(Map.of()).getProperty("spring.lifecycle.timeout-per-shutdown-phase"));
    }

    @Test
    void immediateIsTheOtherPositionAndAnyOtherValueIsRefused() throws IOException {
        assertEquals(Shutdown.IMMEDIATE, bound(Map.of("SECUREDOC_SERVER_SHUTDOWN", "immediate")));
        assertEquals("10s", environment(Map.of("SECUREDOC_SERVER_SHUTDOWN_TIMEOUT", "10s"))
                .getProperty("spring.lifecycle.timeout-per-shutdown-phase"));
        assertThrows(BindException.class, () -> bound(Map.of("SECUREDOC_SERVER_SHUTDOWN", "later")));
    }

    /** A request that takes 4 s (longer than Tomcat's own 2 s wait at a stop); it answers "done" when let finish. */
    private static WebServer serverWith(Shutdown shutdown, CountDownLatch started) {
        TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory(0);
        factory.setAddress(java.net.InetAddress.getLoopbackAddress());
        factory.setShutdown(shutdown);
        factory.addInitializers(context -> context.addServlet("slow", new HttpServlet() {
            @Override
            protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
                started.countDown();
                try {
                    Thread.sleep(4000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                response.getWriter().write("done");
            }
        }).addMapping("/slow"));
        WebServer server = factory.getWebServer();
        server.start();
        return server;
    }

    private static CompletableFuture<HttpResponse<String>> call(WebServer server) {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build().sendAsync(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getPort() + "/slow")).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void gracefulLetsTheRequestInProgressFinish() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        WebServer server = serverWith(Shutdown.GRACEFUL, started);
        try {
            CompletableFuture<HttpResponse<String>> inProgress = call(server);
            assertTrue(started.await(10, TimeUnit.SECONDS));
            CompletableFuture<GracefulShutdownResult> stopped = new CompletableFuture<>();
            server.shutDownGracefully(stopped::complete);

            HttpResponse<String> answer = inProgress.get(10, TimeUnit.SECONDS);
            assertEquals(200, answer.statusCode());
            assertEquals("done", answer.body());
            assertEquals(GracefulShutdownResult.IDLE, stopped.get(10, TimeUnit.SECONDS));
        } finally {
            server.stop();
        }
    }

    @Test
    void immediateCutsTheRequestInProgress() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        WebServer server = serverWith(Shutdown.IMMEDIATE, started);
        CompletableFuture<HttpResponse<String>> inProgress = call(server);
        assertTrue(started.await(10, TimeUnit.SECONDS));
        server.shutDownGracefully(result -> assertEquals(GracefulShutdownResult.IMMEDIATE, result));
        server.stop();

        try {
            HttpResponse<String> answer = inProgress.get(10, TimeUnit.SECONDS);
            assertNotEquals("done", answer.body(), "the request was cut, so its answer never came");
        } catch (ExecutionException cut) {
            // The connection was closed under the request: as expected.
        }
    }
}
