package com.incidentplatform.monitoring;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.incidentplatform.application.monitoring.HealthCheckResult.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HealthCheckClientTest {
    private HttpServer server;
    private ExecutorService handlers;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
            handlers.shutdownNow();
        }
    }

    @Test
    void classifiesStatusAndNeverFollowsAnAllowlistedRedirectOrSendsCredentials() throws IOException {
        startServer();
        var reached = new AtomicInteger();
        var request = new AtomicReference<List<String>>();
        server.createContext("/health", exchange -> {
            request.set(List.of(exchange.getRequestMethod(),
                    String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")),
                    String.valueOf(exchange.getRequestHeaders().getFirst("Cookie"))));
            respond(exchange, 204);
        });
        server.createContext("/down", exchange -> respond(exchange, 503));
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location", url("/target"));
            respond(exchange, 302);
        });
        server.createContext("/target", exchange -> {
            reached.incrementAndGet();
            respond(exchange, 200);
        });

        try (var client = localClient(Duration.ofSeconds(2), "/health", "/down", "/redirect", "/target")) {
            assertThat(client.check(url("/health"))).isEqualTo(SUCCESS);
            assertThat(request.get()).containsExactly("GET", "null", "null");
            assertThat(client.check(url("/down"))).isEqualTo(HTTP_STATUS);
            assertThat(client.check(url("/redirect"))).isEqualTo(HTTP_STATUS);
            assertThat(reached.get()).isZero();
        }
    }

    @Test
    void blocksUnlistedPrivateAndInvalidEndpointsBeforeSending() throws IOException {
        startServer();
        var reached = new AtomicInteger();
        server.createContext("/", exchange -> {
            reached.incrementAndGet();
            respond(exchange, 200);
        });
        var publicOnly = new EndpointPolicy(List.of(url("/public")), List.of());
        try (var client = new HealthCheckClient(properties(Duration.ofSeconds(2)), publicOnly, InetAddress::getAllByName)) {
            assertThat(client.check(url("/unlisted"))).isEqualTo(BLOCKED_DESTINATION);
            assertThat(client.check(url("/public"))).isEqualTo(BLOCKED_DESTINATION);
            assertThat(client.check(url("/public") + "?token=example")).isEqualTo(INVALID_CONFIGURATION);
            assertThat(client.check(url("/public") + "#fragment")).isEqualTo(INVALID_CONFIGURATION);
            assertThat(client.check(url("/public").replace("://", "://user@"))).isEqualTo(INVALID_CONFIGURATION);
            assertThat(client.check(url("/./public"))).isEqualTo(INVALID_CONFIGURATION);
            assertThat(client.check(url("/../public"))).isEqualTo(INVALID_CONFIGURATION);
            assertThat(reached.get()).isZero();
        }
        assertThatThrownBy(() -> new EndpointPolicy(List.of("http://*.example.com/health"), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void distinguishesDnsFailureAndConnectionRefusalFromPolicyBlocks() throws IOException {
        String permitted = "https://healthy.example.org/health";
        var policy = new EndpointPolicy(List.of(permitted), List.of());
        try (var client = new HealthCheckClient(properties(Duration.ofSeconds(2)), policy,
                host -> { throw new UnknownHostException(); })) {
            assertThat(client.check(permitted)).isEqualTo(DNS_FAILURE);
        }
        int port;
        try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = socket.getLocalPort();
        }
        String refused = "http://127.0.0.1:" + port + "/health";
        try (var client = new HealthCheckClient(properties(Duration.ofSeconds(2)),
                new EndpointPolicy(List.of(), List.of(refused)), InetAddress::getAllByName)) {
            assertThat(client.check(refused)).isEqualTo(CONNECTION_FAILURE);
        }
    }

    @Test
    void deadlineBoundsSlowHeadersAndClassificationIgnoresSlowOversizedBodies() throws Exception {
        startServer();
        var releaseHeaders = new CountDownLatch(1);
        var releaseBody = new CountDownLatch(1);
        server.createContext("/slow-headers", exchange -> {
            await(releaseHeaders);
            respond(exchange, 200);
        });
        server.createContext("/large", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 512L * 1024 * 1024);
                await(releaseBody);
            }
        });

        try (var client = localClient(Duration.ofMillis(250), "/slow-headers")) {
            assertThat(client.check(url("/slow-headers"))).isEqualTo(TIMEOUT);
        } finally {
            releaseHeaders.countDown();
        }

        try (var client = localClient(Duration.ofSeconds(3), "/large");
             var worker = Executors.newVirtualThreadPerTaskExecutor()) {
            var response = worker.submit(() -> client.check(url("/large")));
            assertThat(response.get(2, TimeUnit.SECONDS)).isEqualTo(SUCCESS);
        } finally {
            releaseBody.countDown();
        }
    }

    @Test
    void defersWhenAStalledResolverHasExhaustedDnsCapacity() throws Exception {
        String endpoint = "https://healthy.example.org/health";
        var props = new MonitoringProperties(Duration.ofSeconds(1), 1, Duration.ofMillis(100),
                Duration.ofMillis(250), List.of(), List.of());
        var resolving = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var policy = new EndpointPolicy(List.of(endpoint), List.of());
        try (var client = new HealthCheckClient(props, policy, host -> {
            resolving.countDown();
            while (release.getCount() != 0) {
                try {
                    release.await();
                } catch (InterruptedException ignored) {
                    // Simulate a native resolver that cannot be interrupted.
                }
            }
            throw new UnknownHostException();
        })) {
            assertThat(client.check(endpoint)).isEqualTo(TIMEOUT);
            assertThat(resolving.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(client.check(endpoint)).isEqualTo(DEFERRED);
        } finally {
            release.countDown();
        }
    }

    @Test
    void mixedDnsAnswersAndMetadataAreBlockedEvenWhenOneAnswerIsAllowed() throws IOException {
        String approved = "https://healthy.example.org/health";
        var policy = new EndpointPolicy(List.of(approved), List.of("http://169.254.169.254/health"));
        assertThat(policy.permitsAddresses(policy.destination(approved), new InetAddress[]{
                InetAddress.getByName("8.8.8.8"), InetAddress.getByName("127.0.0.1")})).isFalse();
        assertThat(policy.permitsAddresses(policy.destination("http://169.254.169.254/health"),
                new InetAddress[]{InetAddress.getByName("169.254.169.254")})).isFalse();
        assertThat(policy.destination("HTTPS://Healthy.Example.Org:443/health")).isEqualTo(policy.destination(approved));
    }

    private void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        handlers = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(handlers);
        server.start();
    }

    private String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    private HealthCheckClient localClient(Duration deadline, String... paths) {
        var endpoints = java.util.Arrays.stream(paths).map(this::url).toList();
        return new HealthCheckClient(properties(deadline), new EndpointPolicy(List.of(), endpoints),
                InetAddress::getAllByName);
    }

    private MonitoringProperties properties(Duration deadline) {
        return new MonitoringProperties(Duration.ofSeconds(1), 2, Duration.ofMillis(200), deadline, List.of(), List.of());
    }

    private static void respond(HttpExchange exchange, int status) throws IOException {
        try (exchange) {
            exchange.sendResponseHeaders(status, -1);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
