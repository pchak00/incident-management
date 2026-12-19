package com.incidentplatform.monitoring;

import com.incidentplatform.Repository.ServiceRepository;
import com.incidentplatform.application.monitoring.CheckSnapshot;
import com.incidentplatform.application.monitoring.HealthCheckResult;
import com.incidentplatform.application.monitoring.HealthCheckResultProcessor;
import com.incidentplatform.application.monitoring.ServiceReactivated;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

final class HealthCheckScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(HealthCheckScheduler.class);

    private final ServiceRepository services;
    private final HealthCheckClient client;
    private final HealthCheckResultProcessor processor;
    private final Executor executor;
    private final MeterRegistry metrics;
    private final Clock clock;
    private final Map<Long, Schedule> schedules = new HashMap<>();

    HealthCheckScheduler(ServiceRepository services, HealthCheckClient client, HealthCheckResultProcessor processor,
                         Executor executor, MeterRegistry metrics, Clock clock) {
        this.services = services;
        this.client = client;
        this.processor = processor;
        this.executor = executor;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${incident.monitoring.poll-delay:1s}")
    void poll() {
        List<CheckSnapshot> active;
        try {
            active = services.findActiveCheckSnapshots();
        } catch (RuntimeException ex) {
            outcome("poll_error");
            LOG.warn("event=monitoring_poll_error exception_type={}", ex.getClass().getSimpleName());
            return;
        }
        Instant now = clock.instant();
        synchronized (schedules) {
            Set<Long> activeIds = new HashSet<>();
            var due = new ArrayList<DueCheck>();
            for (CheckSnapshot snapshot : active) {
                activeIds.add(snapshot.serviceId());
                Schedule schedule = schedules.computeIfAbsent(snapshot.serviceId(), ignored -> new Schedule(now));
                Instant dueAt = schedule.dueAt(snapshot.intervalSeconds());
                if (!schedule.inFlight && snapshot.revision() >= schedule.activationRevision && !dueAt.isAfter(now)) {
                    due.add(new DueCheck(snapshot, schedule, dueAt));
                }
            }
            schedules.entrySet().removeIf(entry -> !activeIds.contains(entry.getKey()) && !entry.getValue().inFlight);
            due.sort(Comparator.comparing(DueCheck::dueAt).thenComparingLong(check -> check.snapshot().serviceId()));
            for (DueCheck check : due) {
                if (!submit(check.snapshot(), check.schedule())) {
                    break;
                }
            }
        }
    }

    @TransactionalEventListener
    void onReactivated(ServiceReactivated event) {
        synchronized (schedules) {
            Schedule schedule = schedules.get(event.serviceId());
            if (schedule != null && event.revision() > schedule.activationRevision
                    && event.revision() > schedule.attemptedRevision) {
                schedule.activationRevision = event.revision();
                schedule.completedAt = null;
                schedule.eligibleSince = clock.instant();
            }
        }
    }

    private boolean submit(CheckSnapshot snapshot, Schedule schedule) {
        long previousAttempt = schedule.attemptedRevision;
        schedule.attemptedRevision = snapshot.revision();
        schedule.inFlight = true;
        try {
            executor.execute(() -> check(snapshot, schedule));
            return true;
        } catch (RejectedExecutionException ex) {
            schedule.attemptedRevision = previousAttempt;
            schedule.inFlight = false;
            metrics.counter("incident.monitoring.dispatched.deferred").increment();
            return false;
        } catch (RuntimeException ex) {
            schedule.attemptedRevision = previousAttempt;
            schedule.inFlight = false;
            throw ex;
        }
    }

    private void check(CheckSnapshot snapshot, Schedule schedule) {
        boolean defer = false;
        try {
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            if (services.findActiveCheckSnapshot(snapshot.serviceId()).filter(snapshot::equals).isEmpty()) {
                outcome("stale");
                defer = true;
                return;
            }

            metrics.counter("incident.monitoring.checks.attempted").increment();
            long started = System.nanoTime();
            HealthCheckResult result;
            try {
                result = client.check(snapshot.url());
            } finally {
                metrics.timer("incident.monitoring.check.latency").record(System.nanoTime() - started, TimeUnit.NANOSECONDS);
            }
            metrics.counter("incident.monitoring.checks.completed", "category", label(result)).increment();
            if (result.isObservation() && !Thread.currentThread().isInterrupted()) {
                var outcome = processor.process(snapshot, result);
                outcome(label(outcome));
                if (outcome == HealthCheckResultProcessor.Outcome.INCIDENT_CREATED) {
                    LOG.info("event=monitoring_incident_created service_id={}", snapshot.serviceId());
                }
            }
            defer = result == HealthCheckResult.DEFERRED;
        } catch (RuntimeException ex) {
            outcome("internal_error");
            LOG.warn("event=monitoring_check_internal_error exception_type={}", ex.getClass().getSimpleName());
        } finally {
            synchronized (schedules) {
                schedule.inFlight = false;
                if (!defer && snapshot.revision() >= schedule.activationRevision) {
                    schedule.completedAt = clock.instant();
                }
            }
        }
    }

    private void outcome(String label) {
        metrics.counter("incident.monitoring.results", "outcome", label).increment();
    }

    private static String label(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private record DueCheck(CheckSnapshot snapshot, Schedule schedule, Instant dueAt) {}

    private static final class Schedule {
        private Instant eligibleSince;
        private Instant completedAt;
        private long attemptedRevision = -1;
        private long activationRevision = -1;
        private boolean inFlight;

        private Schedule(Instant eligibleSince) {
            this.eligibleSince = eligibleSince;
        }

        private Instant dueAt(int intervalSeconds) {
            return completedAt == null ? eligibleSince : completedAt.plusSeconds(intervalSeconds);
        }
    }
}
