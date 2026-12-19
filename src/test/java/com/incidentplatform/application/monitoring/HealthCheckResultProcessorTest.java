package com.incidentplatform.application.monitoring;

import com.incidentplatform.Entity.Engineer;
import com.incidentplatform.Entity.HealthStatus;
import com.incidentplatform.Entity.IncidentEventType;
import com.incidentplatform.Entity.IncidentStatusType;
import com.incidentplatform.Repository.EngineerRepository;
import com.incidentplatform.Repository.IncidentRepository;
import com.incidentplatform.Repository.ServiceRepository;
import com.incidentplatform.application.ServiceManagement;
import com.incidentplatform.support.PostgresTestConfiguration;
import com.incidentplatform.support.TrustedIncidentCallerTestConfiguration;
import com.incidentplatform.support.TrustedIncidentCallerTestConfiguration.TestCaller;
import com.incidentplatform.support.TrustedIncidentCallerTestConfiguration.Scope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.incidentplatform.application.monitoring.HealthCheckResult.*;
import static com.incidentplatform.application.monitoring.HealthCheckResultProcessor.Outcome.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import({PostgresTestConfiguration.class, TrustedIncidentCallerTestConfiguration.class})
class HealthCheckResultProcessorTest {
    private static final String URL_A = "https://example.com/health";
    private static final String URL_B = "https://example.com/ready";
    @Autowired ServiceManagement management;
    @Autowired ServiceRepository services;
    @Autowired IncidentRepository incidents;
    @Autowired EngineerRepository engineers;
    @Autowired HealthCheckResultProcessor processor;
    @Autowired TransactionTemplate transaction;
    @Autowired JdbcTemplate jdbc;
    private final List<Long> serviceIds = new ArrayList<>();
    private Long engineerId;

    @Autowired TestCaller caller;
    private long adminId;
    private Scope identity;

    @BeforeEach
    void authenticateAdministrator() {
        adminId = caller.persistAdministrator(engineers);
        identity = caller.as(adminId);
    }

    @AfterEach
    void cleanUp() {
        identity.close();
        engineers.deleteById(adminId);
        for (long id : serviceIds) {
            jdbc.update("DELETE FROM incident_events WHERE incident_id IN (SELECT id FROM incidents WHERE service_id = ?)", id);
            jdbc.update("DELETE FROM incidents WHERE service_id = ?", id);
            services.deleteById(id);
        }
        if (engineerId != null) {
            engineers.deleteById(engineerId);
        }
    }

    @Test
    void createsOnThirdFailureAndKeepsRepeatedHealthTransitionsOnOneIncident() {
        CheckSnapshot snapshot = register();
        long id = snapshot.serviceId();

        assertThat(processor.process(snapshot, HTTP_STATUS)).isEqualTo(APPLIED);
        assertThat(management.get(id).status()).isEqualTo(HealthStatus.UNKNOWN);
        assertThat(processor.process(snapshot, CONNECTION_FAILURE)).isEqualTo(APPLIED);
        assertThat(management.get(id).status()).isEqualTo(HealthStatus.FAILING);
        assertThat(history(id)).isEmpty();

        assertThat(processor.process(snapshot, TIMEOUT)).isEqualTo(INCIDENT_CREATED);
        long incident = history(id).getFirst().id();
        assertThat(history(id)).containsExactly(new IncidentState(incident, IncidentStatusType.OPEN,
                List.of(IncidentEventType.CREATED)));
        processor.process(snapshot, HTTP_STATUS);
        assertThat(management.get(id).consecutiveFailures()).isEqualTo(4);

        processor.process(snapshot, SUCCESS);
        processor.process(snapshot, SUCCESS);
        assertThat(management.get(id).status()).isEqualTo(HealthStatus.HEALTHY);
        assertThat(management.get(id).consecutiveFailures()).isZero();
        failThree(snapshot);
        processor.process(snapshot, HTTP_STATUS);
        processor.process(snapshot, SUCCESS);
        assertThat(history(id)).containsExactly(new IncidentState(incident, IncidentStatusType.OPEN, List.of(
                IncidentEventType.CREATED, IncidentEventType.SERVICE_RECOVERED,
                IncidentEventType.SERVICE_UNHEALTHY, IncidentEventType.SERVICE_RECOVERED)));
    }

    @Test
    void continuousFailureAfterManualResolutionAndEndpointChangeRequiresARealRecovery() {
        CheckSnapshot snapshot = register();
        long id = snapshot.serviceId();
        failThree(snapshot);
        transaction.executeWithoutResult(ignored -> {
            services.findByIdForUpdate(id).orElseThrow();
            var incident = incidents.findUnresolvedByServiceIdForUpdate(id).orElseThrow();
            var engineer = engineers.save(new Engineer("Responder", "SRE", "phase3-responder@example.com"));
            engineerId = engineer.getId();
            incident.acknowledgeIncident(engineer);
            incident.assignEngineer(engineer, engineer);
            incident.resolve(engineer);
        });

        var resolved = history(id).getFirst();
        failThree(snapshot);
        management.update(id, null, URL_B, null);
        var newEndpoint = capture(id);
        failThree(newEndpoint);
        assertThat(management.get(id).status()).isEqualTo(HealthStatus.UNHEALTHY);
        assertThat(history(id)).containsExactly(resolved);

        processor.process(newEndpoint, SUCCESS);
        assertThat(history(id)).containsExactly(resolved);
        failThree(newEndpoint);
        assertThat(history(id)).hasSize(2).contains(resolved);
        assertThat(history(id).getFirst().status()).isEqualTo(IncidentStatusType.OPEN);
    }

    @Test
    void dropsSupersededConfigurationsAndInactivityButKeepsResultsAfterRename() {
        CheckSnapshot initial = register();
        long id = initial.serviceId();
        processor.process(initial, HTTP_STATUS);
        management.update(id, null, URL_B, null);
        assertThat(processor.process(initial, HTTP_STATUS)).isEqualTo(STALE);
        management.update(id, null, URL_A, null);
        assertThat(processor.process(initial, SUCCESS)).isEqualTo(STALE);

        var beforeToggle = capture(id);
        management.deactivate(id);
        assertThat(processor.process(beforeToggle, SUCCESS)).isEqualTo(STALE);
        management.activate(id);
        assertThat(processor.process(beforeToggle, SUCCESS)).isEqualTo(STALE);

        var beforeInterval = capture(id);
        management.update(id, null, null, 45);
        assertThat(processor.process(beforeInterval, HTTP_STATUS)).isEqualTo(STALE);

        var beforeRename = capture(id);
        assertThat(processor.process(new CheckSnapshot(id, URL_B, beforeRename.revision(), 45), SUCCESS))
                .isEqualTo(STALE);
        assertThat(processor.process(new CheckSnapshot(Long.MAX_VALUE, URL_A, 0, 30), SUCCESS)).isEqualTo(STALE);
        assertThat(management.get(id).status()).isEqualTo(HealthStatus.UNKNOWN);
        assertThat(management.get(id).consecutiveFailures()).isZero();
        assertThat(history(id)).isEmpty();

        management.update(id, "Renamed", null, null);
        assertThat(processor.process(beforeRename, SUCCESS)).isEqualTo(APPLIED);
        assertThat(management.get(id).status()).isEqualTo(HealthStatus.HEALTHY);
        for (var skipped : List.of(BLOCKED_DESTINATION, INVALID_CONFIGURATION, CANCELLED, DEFERRED)) {
            assertThat(processor.process(beforeRename, skipped)).isEqualTo(SKIPPED);
        }
        assertThat(management.get(id).consecutiveFailures()).isZero();
    }

    @Test
    void concurrentThresholdResultsSerializeOnTheServiceBeforeIncidentCreation() throws Exception {
        var snapshot = register();
        processor.process(snapshot, HTTP_STATUS);
        processor.process(snapshot, HTTP_STATUS);
        var ready = new CyclicBarrier(2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var calls = pool.invokeAll(List.of(
                    () -> { ready.await(5, TimeUnit.SECONDS); return processor.process(snapshot, HTTP_STATUS); },
                    () -> { ready.await(5, TimeUnit.SECONDS); return processor.process(snapshot, HTTP_STATUS); }),
                    10, TimeUnit.SECONDS);
            assertThat(List.of(calls.get(0).get(), calls.get(1).get()))
                    .containsExactlyInAnyOrder(INCIDENT_CREATED, APPLIED);
        }
        assertThat(management.get(snapshot.serviceId()).consecutiveFailures()).isEqualTo(4);
        assertThat(history(snapshot.serviceId())).singleElement()
                .satisfies(incident -> assertThat(incident.events()).containsExactly(IncidentEventType.CREATED));
    }

    @Test
    void forcedRollbackRevertsServiceStateIncidentAndCreatedEventTogether() {
        var snapshot = register();
        processor.process(snapshot, HTTP_STATUS);
        processor.process(snapshot, HTTP_STATUS);

        assertThatThrownBy(() -> transaction.executeWithoutResult(ignored -> {
            assertThat(processor.process(snapshot, HTTP_STATUS)).isEqualTo(INCIDENT_CREATED);
            incidents.flush();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM incident_events", Integer.class)).isEqualTo(1);
            throw new IllegalStateException("force rollback");
        })).isInstanceOf(IllegalStateException.class).hasMessage("force rollback");

        assertThat(management.get(snapshot.serviceId()).status()).isEqualTo(HealthStatus.FAILING);
        assertThat(management.get(snapshot.serviceId()).consecutiveFailures()).isEqualTo(2);
        assertThat(history(snapshot.serviceId())).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM incident_events", Integer.class)).isZero();
    }

    @Test
    void saturatesTheFailureCounterOnAnAlreadyConfirmedOutage() {
        var snapshot = register();
        jdbc.update("""
                UPDATE monitored_services SET status = 'UNHEALTHY', consecutive_failures = ?
                WHERE id = ?
                """, Integer.MAX_VALUE, snapshot.serviceId());
        assertThat(processor.process(snapshot, HTTP_STATUS)).isEqualTo(APPLIED);
        assertThat(management.get(snapshot.serviceId()).consecutiveFailures()).isEqualTo(Integer.MAX_VALUE);
        assertThat(history(snapshot.serviceId())).isEmpty();
    }

    private CheckSnapshot register() {
        long id = management.register("Payments", URL_A, 30).id();
        serviceIds.add(id);
        return capture(id);
    }

    private CheckSnapshot capture(long id) {
        return services.findActiveCheckSnapshot(id).orElseThrow();
    }

    private void failThree(CheckSnapshot snapshot) {
        for (int i = 0; i < 3; i++) {
            processor.process(snapshot, HTTP_STATUS);
        }
    }

    private List<IncidentState> history(long id) {
        return transaction.execute(ignored -> incidents.findAllByServiceAffectedIdOrderByCreatedAtDesc(id).stream()
                .map(incident -> new IncidentState(incident.getId(), incident.getStatus(),
                        incident.getActivityTimeline().stream().map(event -> event.getEventType()).toList()))
                .toList());
    }

    private record IncidentState(long id, IncidentStatusType status, List<IncidentEventType> events) {}
}
