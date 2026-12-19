package com.incidentplatform.application.incident;

import com.incidentplatform.Entity.Engineer;
import com.incidentplatform.Entity.HealthStatus;
import com.incidentplatform.Entity.Incident;
import com.incidentplatform.Entity.IncidentEventType;
import com.incidentplatform.Entity.IncidentStatusType;
import com.incidentplatform.Entity.Service;
import com.incidentplatform.Repository.EngineerRepository;
import com.incidentplatform.Repository.IncidentRepository;
import com.incidentplatform.Repository.ServiceRepository;
import com.incidentplatform.application.ManagementException;
import com.incidentplatform.support.PostgresTestConfiguration;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
@Transactional
class IncidentQueryServiceTest {
    @Autowired IncidentQueryService queries;
    @Autowired IncidentRepository incidents;
    @Autowired EngineerRepository engineers;
    @Autowired ServiceRepository services;
    @Autowired EntityManager entityManager;
    @Autowired JdbcTemplate jdbc;

    @Test
    void usesIdAsThePageTieBreakerAndCombinesFilters() {
        var engineer = engineer("Alex");
        var service = service("Payments");
        var other = service("Notifications");

        var resolved = new Incident(service, "Older resolved outage");
        resolved.acknowledgeIncident(engineer);
        resolved.assignEngineer(engineer, engineer);
        resolved.resolve(engineer);
        incidents.saveAndFlush(resolved);
        var open = incidents.saveAndFlush(new Incident(service, "Latest payment outage"));
        var working = new Incident(other, "Notification outage");
        working.acknowledgeIncident(engineer);
        working.assignEngineer(engineer, engineer);
        incidents.saveAndFlush(working);
        jdbc.update("UPDATE incidents SET created_at = TIMESTAMPTZ '2020-01-01 00:00:00+00'");
        entityManager.clear();

        var firstPage = queries.list(null, null, false, null, 0, 2);
        assertThat(firstPage.getTotalElements()).isEqualTo(3);
        assertThat(firstPage.getContent()).extracting(IncidentView::id).containsExactly(working.getId(), open.getId());
        assertThat(queries.list(null, null, false, null, 1, 2).getContent())
                .extracting(IncidentView::id).containsExactly(resolved.getId());
        assertThat(queries.list(IncidentStatusType.OPEN, service.getId(), true, null, 0, 20))
                .extracting(IncidentView::id).containsExactly(open.getId());
        assertThat(queries.list(IncidentStatusType.RESOLVED, service.getId(), true, null, 0, 20)).isEmpty();
        assertThat(queries.list(null, null, true, engineer.getId(), 0, 20))
                .extracting(IncidentView::id).containsExactly(working.getId());
    }

    @Test
    void returnsCurrentHealthAndEngineerSummariesAndPagesTheTimelineInChronologicalOrder() {
        var responder = engineer("Alex");
        var administrator = engineer("Sam");
        var service = service("Payments");
        var incident = new Incident(service, "Outage");
        incident.acknowledgeIncident(responder);
        incident.assignEngineer(administrator, responder);
        incident.createReport(responder, "Analysis");
        incidents.saveAndFlush(incident);
        service.recordSuccessfulCheck();
        services.flush();
        jdbc.update("UPDATE incident_events SET created_at = TIMESTAMPTZ '2020-01-01 00:00:00+00'");
        entityManager.clear();

        var view = queries.get(incident.getId());
        assertThat(view.serviceName()).isEqualTo("Payments");
        assertThat(view.serviceHealth()).isEqualTo(HealthStatus.HEALTHY);
        assertThat(view.acknowledgerId()).isEqualTo(responder.getId());
        assertThat(view.acknowledgerName()).isEqualTo("Alex");
        assertThat(view.leadId()).isEqualTo(responder.getId());
        assertThat(view.reportAvailable()).isTrue();

        var firstEvents = queries.timeline(incident.getId(), 0, 2);
        assertThat(firstEvents.getTotalElements()).isEqualTo(3);
        assertThat(firstEvents).extracting(IncidentEventView::type)
                .containsExactly(IncidentEventType.CREATED, IncidentEventType.ACKNOWLEDGED);
        assertThat(firstEvents.getContent().getFirst().actorId()).isNull();
        assertThat(firstEvents.getContent().getLast().actorId()).isEqualTo(responder.getId());
        var assignment = queries.timeline(incident.getId(), 1, 2).getContent().getFirst();
        assertThat(assignment.type()).isEqualTo(IncidentEventType.LEAD_ASSIGNED);
        assertThat(assignment.actorId()).isEqualTo(administrator.getId());
        assertThat(assignment.actorName()).isEqualTo("Sam");
    }

    @Test
    void distinguishesMissingIncidentsAndRejectsUnboundedOrOverflowingPages() {
        assertThatThrownBy(() -> queries.get(Long.MAX_VALUE))
                .isInstanceOfSatisfying(ManagementException.class,
                        ex -> assertThat(ex.kind()).isEqualTo(ManagementException.Kind.NOT_FOUND));
        assertThatThrownBy(() -> queries.timeline(Long.MAX_VALUE, 0, 20))
                .isInstanceOfSatisfying(ManagementException.class,
                        ex -> assertThat(ex.kind()).isEqualTo(ManagementException.Kind.NOT_FOUND));
        assertThatThrownBy(() -> queries.list(null, null, false, null, Integer.MAX_VALUE, 100))
                .isInstanceOfSatisfying(ManagementException.class,
                        ex -> assertThat(ex.kind()).isEqualTo(ManagementException.Kind.INVALID_INPUT));
    }

    private Engineer engineer(String name) {
        return engineers.save(new Engineer(name, "SRE", name + "@example.com"));
    }

    private Service service(String name) {
        return services.save(new Service(name, "https://example.com/health"));
    }
}
