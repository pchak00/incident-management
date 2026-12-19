package com.incidentplatform.monitoring;

import com.incidentplatform.Repository.ServiceRepository;
import com.incidentplatform.application.monitoring.CheckSnapshot;
import com.incidentplatform.application.monitoring.HealthCheckResultProcessor;
import com.incidentplatform.application.monitoring.ServiceReactivated;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static com.incidentplatform.application.monitoring.HealthCheckResult.SUCCESS;
import static com.incidentplatform.application.monitoring.HealthCheckResultProcessor.Outcome.APPLIED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HealthCheckSchedulerTest {
    private final ServiceRepository services = mock(ServiceRepository.class);
    private final HealthCheckClient client = mock(HealthCheckClient.class);
    private final HealthCheckResultProcessor processor = mock(HealthCheckResultProcessor.class);
    private final AtomicReference<List<CheckSnapshot>> active = new AtomicReference<>(List.of());
    private final MutableClock clock = new MutableClock();
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();

    @BeforeEach
    void setUp() {
        when(services.findActiveCheckSnapshots()).thenAnswer(call -> active.get());
        when(services.findActiveCheckSnapshot(anyLong())).thenAnswer(call -> {
            long id = call.getArgument(0);
            return active.get().stream().filter(snapshot -> snapshot.serviceId() == id).findFirst();
        });
        when(client.check(any())).thenReturn(SUCCESS);
        when(processor.process(any(), any())).thenReturn(APPLIED);
    }

    @Test
    void usesEachIntervalFromCompletionAndAppliesIntervalChanges() {
        var fast = snapshot(1, 0, 5);
        var slow = snapshot(2, 0, 15);
        when(client.check(fast.url())).thenAnswer(ignored -> {
            clock.advance(3);
            return SUCCESS;
        });
        active.set(List.of(fast, slow));
        var scheduler = scheduler(Runnable::run);
        scheduler.poll();

        clock.advance(4);
        scheduler.poll();
        verify(client, times(1)).check(fast.url());
        verify(client, times(1)).check(slow.url());

        clock.advance(1);
        scheduler.poll();
        verify(client, times(2)).check(fast.url());

        var updated = snapshot(2, 1, 8);
        active.set(List.of(fast, updated));
        scheduler.poll();
        verify(processor).process(updated, SUCCESS);
        verify(client, times(2)).check(slow.url());
    }

    @Test
    void defersCapacityRejectionsInDueOrderAndSkipsServicesThatBecameInactive() {
        var first = snapshot(1, 0, 30);
        var second = snapshot(2, 0, 30);
        var worker = new OneSlotExecutor();
        active.set(List.of(second, first));
        var scheduler = scheduler(worker);
        scheduler.poll();
        scheduler.poll();
        assertThat(metrics.get("incident.monitoring.dispatched.deferred").counter().count()).isGreaterThan(0);

        active.set(List.of(second));
        worker.runPending();
        verify(client, never()).check(first.url());
        scheduler.poll();
        worker.runPending();
        verify(client).check(second.url());

        active.set(List.of(first, second));
        scheduler.poll();
        worker.runPending();
        verify(client).check(first.url());
    }

    @Test
    void promptsReactivationEvenWhenTheInactivePeriodFallsBetweenPolls() {
        var original = snapshot(1, 0, 600);
        var reactivated = snapshot(1, 2, 600);
        active.set(List.of(original));
        var scheduler = scheduler(Runnable::run);
        scheduler.poll();

        active.set(List.of(reactivated));
        scheduler.onReactivated(new ServiceReactivated(1, 2));
        scheduler.poll();

        verify(processor).process(original, SUCCESS);
        verify(processor).process(reactivated, SUCCESS);
    }

    @Test
    void waitsForAnOldInFlightTaskButDoesNotDelayTheReactivatedCheck() {
        var original = snapshot(1, 0, 600);
        var reactivated = snapshot(1, 2, 600);
        active.set(List.of(original));
        var scheduler = scheduler(Runnable::run);
        when(client.check(original.url())).thenAnswer(ignored -> {
            active.set(List.of(reactivated));
            scheduler.onReactivated(new ServiceReactivated(1, 2));
            scheduler.poll();
            verify(processor, never()).process(reactivated, SUCCESS);
            return SUCCESS;
        }).thenReturn(SUCCESS);

        scheduler.poll();
        scheduler.poll();
        verify(processor).process(reactivated, SUCCESS);
    }

    @Test
    void runsDifferentServicesConcurrentlyWithoutOverlappingEitherService() throws Exception {
        var first = snapshot(1, 0, 30);
        var second = snapshot(2, 0, 30);
        var bothRunning = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        var completed = new CountDownLatch(2);
        when(client.check(any())).thenAnswer(ignored -> {
            bothRunning.countDown();
            await(release);
            return SUCCESS;
        });
        when(processor.process(any(), any())).thenAnswer(ignored -> {
            completed.countDown();
            return APPLIED;
        });
        active.set(List.of(first, second));

        try (var workers = new MonitoringExecutor(2, Duration.ofSeconds(2))) {
            var scheduler = scheduler(workers);
            scheduler.poll();
            try {
                assertThat(bothRunning.await(5, TimeUnit.SECONDS)).isTrue();
                scheduler.poll();
                verify(client, times(1)).check(first.url());
                verify(client, times(1)).check(second.url());
                assertThat(workers.activeCount()).isEqualTo(2);
            } finally {
                release.countDown();
            }
            assertThat(completed.await(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void clearsInFlightStateAfterAnUnexpectedClientException() {
        var target = snapshot(1, 0, 5);
        active.set(List.of(target));
        when(client.check(target.url())).thenThrow(new IllegalStateException()).thenReturn(SUCCESS);
        var scheduler = scheduler(Runnable::run);
        scheduler.poll();
        verify(processor, never()).process(any(), any());

        clock.advance(5);
        scheduler.poll();
        verify(processor).process(target, SUCCESS);
    }

    @Test
    void executorRejectsWithoutQueueingAndInterruptsRemainingWorkOnShutdown() throws Exception {
        var started = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        var workers = new MonitoringExecutor(1, Duration.ofMillis(50));
        try (workers) {
            workers.execute(() -> {
                started.countDown();
                try {
                    new CountDownLatch(1).await();
                } catch (InterruptedException ex) {
                    interrupted.countDown();
                    Thread.currentThread().interrupt();
                }
            });
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> workers.execute(() -> {})).isInstanceOf(RejectedExecutionException.class);
        }
        assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
        assertThatThrownBy(() -> workers.execute(() -> {})).isInstanceOf(RejectedExecutionException.class);
    }

    private HealthCheckScheduler scheduler(Executor executor) {
        return new HealthCheckScheduler(services, client, processor, executor, metrics, clock);
    }

    private static CheckSnapshot snapshot(long id, long revision, int interval) {
        return new CheckSnapshot(id, "http://127.0.0.1/" + id, revision, interval);
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        }
    }

    private static final class OneSlotExecutor implements Executor {
        private Runnable pending;

        @Override
        public void execute(Runnable command) {
            if (pending != null) {
                throw new RejectedExecutionException();
            }
            pending = command;
        }

        void runPending() {
            Runnable next = pending;
            pending = null;
            next.run();
        }
    }

    private static final class MutableClock extends Clock {
        private volatile Instant now = Instant.EPOCH;

        void advance(long seconds) {
            now = now.plusSeconds(seconds);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(now, zone);
        }
    }
}
