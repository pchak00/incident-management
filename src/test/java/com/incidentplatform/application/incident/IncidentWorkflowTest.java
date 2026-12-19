package com.incidentplatform.application.incident;

import com.incidentplatform.Entity.Engineer;
import com.incidentplatform.Entity.EngineerRole;
import com.incidentplatform.Entity.HealthStatus;
import com.incidentplatform.Entity.IncidentEventType;
import com.incidentplatform.Entity.IncidentStatusType;
import com.incidentplatform.Entity.Service;
import com.incidentplatform.Repository.EngineerRepository;
import com.incidentplatform.Repository.ServiceRepository;
import com.incidentplatform.application.EngineerManagement;
import com.incidentplatform.application.ManagementException;
import com.incidentplatform.application.monitoring.CheckSnapshot;
import com.incidentplatform.application.monitoring.HealthCheckResult;
import com.incidentplatform.application.monitoring.HealthCheckResultProcessor;
import com.incidentplatform.support.PostgresTestConfiguration;
import com.incidentplatform.support.TrustedIncidentCallerTestConfiguration;
import com.incidentplatform.support.TrustedIncidentCallerTestConfiguration.TestCaller;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static com.incidentplatform.application.ManagementException.Kind.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@SpringBootTest
@Import({PostgresTestConfiguration.class, TrustedIncidentCallerTestConfiguration.class})
class IncidentWorkflowTest {
    @Autowired IncidentManagementService commands;
    @Autowired IncidentQueryService queries;
    @Autowired IncidentReportService reports;
    @Autowired HealthCheckResultProcessor monitoring;
    @Autowired ServiceRepository services;
    @Autowired EngineerRepository engineers;
    @Autowired EngineerManagement engineerManagement;
    @Autowired TestCaller caller;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transaction;

    private CheckSnapshot target;
    private long incident;
    private long responder;
    private long otherResponder;
    private long admin;
    private long noRoles;

    @BeforeEach
    void createFixture() {
        long service = services.save(new Service("Payments", "https://example.com/health")).getId();
        target = services.findActiveCheckSnapshot(service).orElseThrow();
        responder = engineer("Responder", EngineerRole.RESPONDER);
        otherResponder = engineer("Other", EngineerRole.RESPONDER);
        admin = engineer("Admin", EngineerRole.ADMIN);
        noRoles = engineer("Observer");
        failThreeChecks();
        incident = queries.list(IncidentStatusType.OPEN, service, true, null, 0, 20)
                .getContent().getFirst().id();
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM incident_reports WHERE incident_id IN (SELECT id FROM incidents WHERE service_id = ?)",
                target.serviceId());
        jdbc.update("DELETE FROM incident_events WHERE incident_id IN (SELECT id FROM incidents WHERE service_id = ?)",
                target.serviceId());
        jdbc.update("DELETE FROM incidents WHERE service_id = ?", target.serviceId());
        services.deleteById(target.serviceId());
        engineers.deleteAllById(List.of(responder, otherResponder, admin, noRoles));
    }

    @Test
    void enforcesLifecycleAndRecordsResponderAdminAndLeadIndependently() {
        fails(() -> as(admin, () -> commands.assign(incident, responder)), CONFLICT);
        fails(() -> as(admin, () -> commands.resolve(incident)), CONFLICT);
        fails(() -> as(noRoles, () -> commands.acknowledge(incident)), FORBIDDEN);

        assertThat(as(responder, () -> commands.acknowledge(incident)).acknowledgerId()).isEqualTo(responder);
        fails(() -> as(otherResponder, () -> commands.acknowledge(incident)), CONFLICT);
        fails(() -> as(responder, () -> commands.assign(incident, responder)), FORBIDDEN);
        fails(() -> as(admin, () -> commands.assign(incident, noRoles)), FORBIDDEN);
        fails(() -> as(admin, () -> commands.assign(incident, Long.MAX_VALUE)), NOT_FOUND);

        assertThat(as(admin, () -> commands.assign(incident, responder)).leadId()).isEqualTo(responder);
        fails(() -> as(admin, () -> commands.assign(incident, otherResponder)), CONFLICT);
        fails(() -> as(otherResponder, () -> commands.resolve(incident)), FORBIDDEN);
        assertThat(as(responder, () -> commands.resolve(incident))).satisfies(view -> {
            assertThat(view.status()).isEqualTo(IncidentStatusType.RESOLVED);
            assertThat(view.serviceHealth()).isEqualTo(HealthStatus.UNHEALTHY);
            assertThat(view.reportAvailable()).isFalse();
        });
        fails(() -> as(responder, () -> commands.resolve(incident)), CONFLICT);

        assertThat(events()).extracting(IncidentEventView::type).containsExactly(
                IncidentEventType.CREATED, IncidentEventType.ACKNOWLEDGED, IncidentEventType.LEAD_ASSIGNED,
                IncidentEventType.RESOLVED);
        assertThat(events()).extracting(IncidentEventView::actorId).containsExactly(null, responder, admin, responder);
        failThreeChecks();
        assertThat(queries.list(null, target.serviceId(), false, null, 0, 20)).hasSize(1);
    }

    @Test
    void adminCanSelfAssignAndCanResolveAfterTheLeadLosesResponsePermissions() {
        as(admin, () -> commands.acknowledge(incident));
        assertThat(as(admin, () -> commands.assign(incident, admin)).leadId()).isEqualTo(admin);
        assertThat(events().getLast().actorId()).isEqualTo(admin);
        assertThat(as(admin, () -> commands.resolve(incident)).status()).isEqualTo(IncidentStatusType.RESOLVED);

        monitoring.process(target, HealthCheckResult.SUCCESS);
        failThreeChecks();
        long next = queries.list(null, target.serviceId(), true, null, 0, 20).getContent().getFirst().id();
        as(responder, () -> commands.acknowledge(next));
        as(admin, () -> commands.assign(next, responder));
        as(admin, () -> engineerManagement.replaceRoles(responder, Set.of()));
        fails(() -> as(responder, () -> commands.resolve(next)), FORBIDDEN);
        assertThat(as(admin, () -> commands.resolve(next)).status()).isEqualTo(IncidentStatusType.RESOLVED);
        assertThat(queries.timeline(next, 0, 20).getContent().getLast().actorId()).isEqualTo(admin);
    }

    @Test
    void concurrentAcknowledgementAndAssignmentHaveExactlyOneWinnerPerTransition() throws Exception {
        var acknowledgements = race(
                () -> attempt(() -> as(responder, () -> commands.acknowledge(incident))),
                () -> attempt(() -> as(otherResponder, () -> commands.acknowledge(incident))));
        assertOneWinner(acknowledgements);
        long actualAcknowledger = queries.get(incident).acknowledgerId();
        assertThat(actualAcknowledger).isIn(responder, otherResponder);
        assertThat(events().getLast().actorId()).isEqualTo(actualAcknowledger);

        var assignments = race(
                () -> attempt(() -> as(admin, () -> commands.assign(incident, responder))),
                () -> attempt(() -> as(admin, () -> commands.assign(incident, otherResponder))));
        assertOneWinner(assignments);
        assertThat(queries.get(incident).leadId()).isIn(responder, otherResponder);
        assertThat(events()).extracting(IncidentEventView::type).containsExactly(
                IncidentEventType.CREATED, IncidentEventType.ACKNOWLEDGED, IncidentEventType.LEAD_ASSIGNED);
        assertThat(events().getLast().actorId()).isEqualTo(admin);
    }

    @Test
    void acknowledgementWaitsForConcurrentRoleReplacementAndSeesTheRevocation() throws Exception {
        var replacementReady = new CountDownLatch(1);
        var allowRoleCommit = new CountDownLatch(1);
        var commandBackend = new CompletableFuture<Integer>();
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var replacement = workers.submit(() -> transaction.executeWithoutResult(ignored -> {
                as(admin, () -> engineerManagement.replaceRoles(responder, Set.of()));
                replacementReady.countDown();
                awaitRelease(allowRoleCommit);
            }));
            try {
                assertThat(replacementReady.await(5, TimeUnit.SECONDS)).isTrue();
                var command = workers.submit(() -> attempt(() -> transaction.execute(ignored -> {
                    commandBackend.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return as(responder, () -> commands.acknowledge(incident));
                })));
                int backend = commandBackend.get(5, TimeUnit.SECONDS);
                await().atMost(Duration.ofSeconds(5)).until(() -> "Lock".equals(jdbc.queryForObject(
                        "SELECT wait_event_type FROM pg_stat_activity WHERE pid = ?", String.class, backend)));
                allowRoleCommit.countDown();
                replacement.get(5, TimeUnit.SECONDS);
                assertThat(command.get(5, TimeUnit.SECONDS)).isEqualTo("FORBIDDEN");
            } finally {
                allowRoleCommit.countDown();
            }
        }
        assertThat(queries.get(incident).status()).isEqualTo(IncidentStatusType.OPEN);
        assertThat(events()).extracting(IncidentEventView::type).containsExactly(IncidentEventType.CREATED);
    }

    @Test
    void concurrentResolutionAndMonitoringPreserveOneResolutionAndFinalEventOrder() throws Exception {
        as(responder, () -> commands.acknowledge(incident));
        as(admin, () -> commands.assign(incident, responder));
        var outcomes = race(
                () -> attempt(() -> as(admin, () -> commands.resolve(incident))),
                () -> attempt(() -> as(responder, () -> commands.resolve(incident))),
                () -> {
                    monitoring.process(target, HealthCheckResult.SUCCESS);
                    return "MONITORED";
                });
        assertThat(outcomes).containsExactlyInAnyOrder("COMMITTED", "CONFLICT", "MONITORED");
        assertThat(queries.get(incident).serviceHealth()).isEqualTo(HealthStatus.HEALTHY);
        assertThat(queries.get(incident).status()).isEqualTo(IncidentStatusType.RESOLVED);
        assertThat(events().getLast().type()).isEqualTo(IncidentEventType.RESOLVED);
        assertThat(events().stream().filter(e -> e.type() == IncidentEventType.RESOLVED)).hasSize(1);
    }

    @Test
    void reportsRoundTripWithStableAuthorAndCanBeEditedAfterResolution() {
        fails(() -> reports.get(incident), NOT_FOUND);
        fails(() -> as(responder, () -> reports.edit(incident, "Missing report")), NOT_FOUND);
        fails(() -> as(noRoles, () -> reports.create(incident, "Disallowed")), FORBIDDEN);
        String text = "🚀".repeat(20_000);
        var first = as(responder, () -> reports.create(incident, text));
        assertThat(reports.get(incident)).isEqualTo(first);
        assertThat(events()).extracting(IncidentEventView::type).containsExactly(IncidentEventType.CREATED);
        assertThat(queries.get(incident).reportAvailable()).isTrue();
        fails(() -> as(responder, () -> reports.create(incident, "Duplicate")), CONFLICT);

        as(responder, () -> commands.acknowledge(incident));
        as(admin, () -> commands.assign(incident, responder));
        as(admin, () -> commands.resolve(incident));
        fails(() -> as(admin, () -> reports.edit(incident, "Administrator edit")), FORBIDDEN);
        fails(() -> as(otherResponder, () -> reports.edit(incident, "Different responder edit")), FORBIDDEN);
        var edited = as(responder, () -> reports.edit(incident, "<b>Plain text</b>"));
        assertThat(edited.authorId()).isEqualTo(responder);
        assertThat(edited.id()).isEqualTo(first.id());
        assertThat(edited.incidentId()).isEqualTo(first.incidentId());
        assertThat(edited.createdAt()).isEqualTo(first.createdAt());
        assertThat(edited.updatedAt()).isAfter(first.updatedAt());
        assertThat(edited.content()).isEqualTo("<b>Plain text</b>");
        assertThat(reports.get(incident)).isEqualTo(edited);
        as(admin, () -> engineerManagement.replaceRoles(responder, Set.of()));
        fails(() -> as(responder, () -> reports.edit(incident, "Revoked author edit")), FORBIDDEN);
        assertThat(events()).hasSize(4);
    }

    @Test
    void validatesReportContentAndRacingCreatesOnAResolvedIncident() throws Exception {
        as(admin, () -> commands.acknowledge(incident));
        as(admin, () -> commands.assign(incident, admin));
        as(admin, () -> commands.resolve(incident));

        fails(() -> as(responder, () -> reports.create(incident, "  \t")), INVALID_INPUT);
        fails(() -> as(responder, () -> reports.create(incident, "x".repeat(20_001))), INVALID_INPUT);
        assertThat(queries.get(incident).reportAvailable()).isFalse();

        var creations = race(
                () -> attempt(() -> as(responder, () -> reports.create(incident, "Responder report"))),
                () -> attempt(() -> as(admin, () -> reports.create(incident, "Admin report"))));
        assertOneWinner(creations);
        var created = reports.get(incident);
        assertThat(created.authorId()).isIn(responder, admin);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM incident_reports WHERE incident_id = ?",
                Integer.class, incident)).isEqualTo(1);
        fails(() -> as(created.authorId(), () -> reports.edit(incident, "x".repeat(20_001))), INVALID_INPUT);
        fails(() -> as(created.authorId(), () -> reports.edit(incident, " ")), INVALID_INPUT);
        assertThat(reports.get(incident)).isEqualTo(created);
        assertThat(events()).hasSize(4);
    }

    @Test
    void callerIsRequiredAndRollbackPreservesIncidentAndReport() {
        fails(() -> commands.acknowledge(incident), UNAUTHENTICATED);
        fails(() -> reports.create(incident, "No identity"), UNAUTHENTICATED);
        fails(() -> as(admin, () -> commands.acknowledge(Long.MAX_VALUE)), NOT_FOUND);

        assertThatThrownBy(() -> transaction.executeWithoutResult(ignored -> {
            as(responder, () -> commands.acknowledge(incident));
            as(responder, () -> reports.create(incident, "Uncommitted content"));
            assertThat(queries.get(incident).reportAvailable()).isTrue();
            throw new IllegalStateException("rollback fixture");
        })).hasMessage("rollback fixture");
        assertThat(queries.get(incident).status()).isEqualTo(IncidentStatusType.OPEN);
        assertThat(events()).extracting(IncidentEventView::type).containsExactly(IncidentEventType.CREATED);
        fails(() -> reports.get(incident), NOT_FOUND);
    }

    private List<IncidentEventView> events() {
        return queries.timeline(incident, 0, 20).getContent();
    }

    private void failThreeChecks() {
        for (int i = 0; i < 3; i++) {
            monitoring.process(target, HealthCheckResult.HTTP_STATUS);
        }
    }

    private long engineer(String name, EngineerRole... roles) {
        var engineer = new Engineer(name, "SRE", name + "@workflow.example.com");
        engineer.replaceRoles(Set.of(roles));
        return engineers.save(engineer).getId();
    }

    private <T> T as(long id, Supplier<T> action) {
        try (var ignored = caller.as(id)) {
            return action.get();
        }
    }

    private static void fails(Supplier<?> action, ManagementException.Kind kind) {
        assertThatThrownBy(action::get).isInstanceOfSatisfying(ManagementException.class,
                ex -> assertThat(ex.kind()).isEqualTo(kind));
    }

    private static String attempt(Supplier<?> action) {
        try {
            action.get();
            return "COMMITTED";
        } catch (ManagementException ex) {
            return ex.kind().name();
        }
    }

    @SafeVarargs
    private static List<String> race(Callable<String>... actions) throws Exception {
        var barrier = new CyclicBarrier(actions.length);
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = java.util.Arrays.stream(actions).<Callable<String>>map(action -> () -> {
                barrier.await(5, TimeUnit.SECONDS);
                return action.call();
            }).toList();
            var results = workers.invokeAll(tasks, 15, TimeUnit.SECONDS);
            var values = new java.util.ArrayList<String>();
            for (var result : results) {
                values.add(result.get());
            }
            return values;
        }
    }

    private static void assertOneWinner(List<String> outcomes) {
        assertThat(outcomes).containsExactlyInAnyOrder("COMMITTED", "CONFLICT");
    }

    private static void awaitRelease(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        }
    }
}
