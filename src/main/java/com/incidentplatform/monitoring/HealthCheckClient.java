package com.incidentplatform.monitoring;

import com.incidentplatform.application.monitoring.HealthCheckResult;

import javax.net.ssl.SSLException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.NoRouteToHostException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.incidentplatform.application.monitoring.HealthCheckResult.*;

final class HealthCheckClient implements AutoCloseable {
    @FunctionalInterface
    interface Resolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    private final EndpointPolicy policy;
    private final Resolver resolver;
    private final long deadlineNanos;
    private final ThreadPoolExecutor lookups;
    private final ThreadPoolExecutor io;
    private final HttpClient client;

    HealthCheckClient(MonitoringProperties properties, EndpointPolicy policy, Resolver resolver) {
        this.policy = policy;
        this.resolver = resolver;
        deadlineNanos = properties.requestDeadline().toNanos();
        lookups = new ThreadPoolExecutor(properties.workers(), properties.workers(), 0, TimeUnit.MILLISECONDS,
                new SynchronousQueue<>(), Thread.ofPlatform().name("health-dns-", 0).daemon().factory());
        int threads = properties.workers() * 2;
        io = new ThreadPoolExecutor(threads, threads, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(threads * 8), Thread.ofPlatform().name("health-io-", 0).daemon().factory());
        client = HttpClient.newBuilder()
                .executor(io)
                .connectTimeout(properties.connectionTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .proxy(ProxySelector.of(null))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    HealthCheckResult check(String url) {
        if (Thread.currentThread().isInterrupted()) {
            return CANCELLED;
        }
        long deadline = System.nanoTime() + deadlineNanos;
        EndpointPolicy.Destination destination;
        try {
            destination = policy.destination(url);
        } catch (IllegalArgumentException ex) {
            return INVALID_CONFIGURATION;
        }
        if (destination == null) {
            return BLOCKED_DESTINATION;
        }

        try {
            Future<InetAddress[]> lookup = lookups.submit(() -> resolver.resolve(destination.uri().getHost()));
            InetAddress[] addresses;
            try {
                addresses = lookup.get(remaining(deadline), TimeUnit.NANOSECONDS);
            } finally {
                if (!lookup.isDone()) {
                    lookup.cancel(true);
                }
            }
            if (!policy.permitsAddresses(destination, addresses)) {
                return BLOCKED_DESTINATION;
            }
            return Thread.currentThread().isInterrupted() ? CANCELLED : request(destination.uri(), deadline);
        } catch (TimeoutException ex) {
            return TIMEOUT;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return CANCELLED;
        } catch (CancellationException ex) {
            return CANCELLED;
        } catch (RejectedExecutionException ex) {
            return DEFERRED;
        } catch (ExecutionException ex) {
            return classify(ex.getCause());
        }
    }

    private HealthCheckResult request(URI uri, long deadline)
            throws InterruptedException, ExecutionException, TimeoutException {
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofNanos(remaining(deadline)))
                .GET()
                .build();
        var response = client.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
        var observation = response.thenApply(received -> {
            try {
                received.body().close();
            } catch (IOException ex) {
                // The response status is already known even if closing the body reports a connection error.
            }
            return received.statusCode() / 100 == 2 ? SUCCESS : HTTP_STATUS;
        });
        try {
            return observation.get(remaining(deadline), TimeUnit.NANOSECONDS);
        } finally {
            if (!observation.isDone()) {
                response.cancel(true);
            }
        }
    }

    private static long remaining(long deadline) throws TimeoutException {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) {
            throw new TimeoutException();
        }
        return remaining;
    }

    private static HealthCheckResult classify(Throwable failure) {
        boolean ioFailure = false;
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            switch (cause) {
                case HttpTimeoutException ignored -> { return TIMEOUT; }
                case UnknownHostException ignored -> { return DNS_FAILURE; }
                case UnresolvedAddressException ignored -> { return DNS_FAILURE; }
                case SSLException ignored -> { return TLS_FAILURE; }
                case ConnectException ignored -> { return CONNECTION_FAILURE; }
                case NoRouteToHostException ignored -> { return CONNECTION_FAILURE; }
                case RejectedExecutionException ignored -> { return DEFERRED; }
                case CancellationException ignored -> { return CANCELLED; }
                case IOException ignored -> ioFailure = true;
                default -> { }
            }
        }
        if (ioFailure) {
            return NETWORK_IO_FAILURE;
        }
        throw new IllegalStateException("Unexpected health check execution failure.", failure);
    }

    @Override
    public void close() {
        client.shutdownNow();
        lookups.shutdownNow();
        io.shutdownNow();
    }
}
