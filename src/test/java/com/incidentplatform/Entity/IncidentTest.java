package com.incidentplatform.Entity;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IncidentTest {

    @Test
    void rejectsInvalidConstructionArguments() {
        assertThrows(IllegalArgumentException.class,
                () -> new Incident(null, "Payment health checks failed"));
        assertThrows(IllegalArgumentException.class,
                () -> new Incident(service(), " "));
    }

    @Test
    void opensWithCreatedEventAndNoAssignedEngineers() {
        Service service = service();

        Incident incident = new Incident(service, "Payment health checks failed");

        assertEquals(IncidentStatusType.OPEN, incident.getStatus());
        assertSame(service, incident.getServiceAffected());
        assertNotNull(incident.getCreatedAt());
        assertNull(incident.getAcknowledgedBy());
        assertNull(incident.getLeadEngineerAssigned());
        assertNull(incident.getResolvedAt());
        assertEventTypes(incident, IncidentEventType.CREATED);
        assertNull(incident.getActivityTimeline().get(0).getPerformedBy());
    }

    @Test
    void followsAcknowledgedWorkingResolvedLifecycle() {
        Incident incident = incident();
        Engineer sarah = engineer("Sarah", "sarah@example.com");
        Engineer alex = engineer("Alex", "alex@example.com");

        incident.acknowledgeIncident(sarah);
        assertEquals(IncidentStatusType.ACKNOWLEDGED, incident.getStatus());
        assertSame(sarah, incident.getAcknowledgedBy());
        assertNull(incident.getLeadEngineerAssigned());
        assertNull(incident.getResolvedAt());

        incident.assignEngineer(sarah, alex);
        assertEquals(IncidentStatusType.WORKING, incident.getStatus());
        assertSame(sarah, incident.getAcknowledgedBy());
        assertSame(alex, incident.getLeadEngineerAssigned());
        assertNull(incident.getResolvedAt());

        incident.resolve(sarah);
        assertEquals(IncidentStatusType.RESOLVED, incident.getStatus());
        assertSame(sarah, incident.getAcknowledgedBy());
        assertSame(alex, incident.getLeadEngineerAssigned());
        assertNotNull(incident.getResolvedAt());
        assertEventTypes(
                incident,
                IncidentEventType.CREATED,
                IncidentEventType.ACKNOWLEDGED,
                IncidentEventType.LEAD_ASSIGNED,
                IncidentEventType.RESOLVED
        );
        assertSame(sarah, incident.getActivityTimeline().get(3).getPerformedBy());
    }

    @Test
    void recordsTheAdministratorWhoAssignedAnotherEngineerAsLead() {
        Incident incident = incident();
        Engineer administrator = engineer("Sarah", "sarah@example.com");
        administrator.addRole(EngineerRole.ADMIN);
        Engineer responder = engineer("Alex", "alex@example.com");
        responder.addRole(EngineerRole.RESPONDER);
        incident.acknowledgeIncident(responder);

        assertThrows(IllegalArgumentException.class, () -> incident.assignEngineer(null, responder));
        assertThrows(IllegalArgumentException.class, () -> incident.assignEngineer(administrator, null));
        assertEquals(IncidentStatusType.ACKNOWLEDGED, incident.getStatus());
        assertNull(incident.getLeadEngineerAssigned());
        assertEventTypes(incident, IncidentEventType.CREATED, IncidentEventType.ACKNOWLEDGED);

        incident.assignEngineer(administrator, responder);

        assertEquals(IncidentStatusType.WORKING, incident.getStatus());
        assertSame(responder, incident.getLeadEngineerAssigned());
        assertEventTypes(incident, IncidentEventType.CREATED, IncidentEventType.ACKNOWLEDGED,
                IncidentEventType.LEAD_ASSIGNED);
        assertSame(administrator, incident.getActivityTimeline().get(2).getPerformedBy());
    }

    @Test
    void preventsInvalidLifecycleTransitions() {
        Incident incident = incident();
        Engineer engineer = engineer("Sarah", "sarah@example.com");

        assertThrows(IllegalStateException.class,
                () -> incident.assignEngineer(engineer, engineer));
        assertThrows(IllegalStateException.class,
                () -> incident.resolve(engineer));
        assertEquals(IncidentStatusType.OPEN, incident.getStatus());
        assertEventTypes(incident, IncidentEventType.CREATED);

        incident.acknowledgeIncident(engineer);
        assertThrows(IllegalStateException.class,
                () -> incident.acknowledgeIncident(engineer));
        assertEquals(IncidentStatusType.ACKNOWLEDGED, incident.getStatus());
        assertEventTypes(incident, IncidentEventType.CREATED, IncidentEventType.ACKNOWLEDGED);

        incident.assignEngineer(engineer, engineer);
        assertThrows(IllegalStateException.class,
                () -> incident.assignEngineer(engineer, engineer));
        assertEquals(IncidentStatusType.WORKING, incident.getStatus());
        assertEventTypes(
                incident,
                IncidentEventType.CREATED,
                IncidentEventType.ACKNOWLEDGED,
                IncidentEventType.LEAD_ASSIGNED
        );

        incident.resolve(engineer);
        assertThrows(IllegalStateException.class,
                () -> incident.resolve(engineer));
        assertThrows(IllegalStateException.class, incident::recordServiceRecovery);
        assertEventTypes(
                incident,
                IncidentEventType.CREATED,
                IncidentEventType.ACKNOWLEDGED,
                IncidentEventType.LEAD_ASSIGNED,
                IncidentEventType.RESOLVED
        );
    }

    @Test
    void duplicateRecoveryNotificationsAreIdempotentAndDoNotResolveIncident() {
        Incident incident = incident();
        Engineer engineer = engineer("Sarah", "sarah@example.com");

        incident.recordServiceRecovery();
        incident.recordServiceRecovery();

        assertEquals(IncidentStatusType.OPEN, incident.getStatus());
        assertNull(incident.getResolvedAt());
        assertEventTypes(incident, IncidentEventType.CREATED, IncidentEventType.SERVICE_RECOVERED);
        assertNull(incident.getActivityTimeline().get(1).getPerformedBy());

        incident.acknowledgeIncident(engineer);
        incident.assignEngineer(engineer, engineer);
        incident.resolve(engineer);
        assertThrows(IllegalStateException.class, incident::recordServiceRecovery);

        assertEventTypes(
                incident,
                IncidentEventType.CREATED,
                IncidentEventType.SERVICE_RECOVERED,
                IncidentEventType.ACKNOWLEDGED,
                IncidentEventType.LEAD_ASSIGNED,
                IncidentEventType.RESOLVED
        );
    }

    @Test
    void rejectsMonitoringEventsAfterResolutionRegardlessOfPreviousHealthEvents() {
        Incident incidentWithoutHealthEvents = incident();
        Engineer engineer = engineer("Sarah", "sarah@example.com");
        incidentWithoutHealthEvents.acknowledgeIncident(engineer);
        incidentWithoutHealthEvents.assignEngineer(engineer, engineer);
        incidentWithoutHealthEvents.resolve(engineer);

        assertThrows(IllegalStateException.class, incidentWithoutHealthEvents::recordServiceRecovery);
        assertThrows(IllegalStateException.class, incidentWithoutHealthEvents::recordServiceOutage);
        assertEventTypes(
                incidentWithoutHealthEvents,
                IncidentEventType.CREATED,
                IncidentEventType.ACKNOWLEDGED,
                IncidentEventType.LEAD_ASSIGNED,
                IncidentEventType.RESOLVED
        );

        Incident incidentWithRecovery = incident();
        incidentWithRecovery.recordServiceRecovery();
        incidentWithRecovery.acknowledgeIncident(engineer);
        incidentWithRecovery.assignEngineer(engineer, engineer);
        incidentWithRecovery.resolve(engineer);

        assertThrows(IllegalStateException.class, incidentWithRecovery::recordServiceRecovery);
        assertThrows(IllegalStateException.class, incidentWithRecovery::recordServiceOutage);
        assertEventTypes(
                incidentWithRecovery,
                IncidentEventType.CREATED,
                IncidentEventType.SERVICE_RECOVERED,
                IncidentEventType.ACKNOWLEDGED,
                IncidentEventType.LEAD_ASSIGNED,
                IncidentEventType.RESOLVED
        );
    }

    @Test
    void recordsEachRecoveryAndSubsequentOutageTransitionOnce() {
        Incident incident = incident();

        incident.recordServiceOutage();
        incident.recordServiceRecovery();
        incident.recordServiceRecovery();
        incident.recordServiceOutage();
        incident.recordServiceOutage();
        incident.recordServiceRecovery();
        incident.recordServiceRecovery();

        assertEquals(IncidentStatusType.OPEN, incident.getStatus());
        assertEventTypes(
                incident,
                IncidentEventType.CREATED,
                IncidentEventType.SERVICE_RECOVERED,
                IncidentEventType.SERVICE_UNHEALTHY,
                IncidentEventType.SERVICE_RECOVERED
        );
    }

    @Test
    void resolvesManuallyEvenWhenAffectedServiceRemainsUnhealthy() {
        Service service = service();
        for (int failedCheck = 0; failedCheck < Service.FAILURE_THRESHOLD; failedCheck++) {
            service.recordFailedCheck();
        }
        Incident incident = new Incident(service, "Payment health checks failed");
        Engineer engineer = engineer("Sarah", "sarah@example.com");

        incident.acknowledgeIncident(engineer);
        incident.assignEngineer(engineer, engineer);
        incident.resolve(engineer);

        assertEquals(HealthStatus.UNHEALTHY, service.getStatus());
        assertEquals(IncidentStatusType.RESOLVED, incident.getStatus());
        assertNotNull(incident.getResolvedAt());
    }

    @Test
    void timelineCannotBeModifiedOutsideIncident() {
        Incident incident = incident();

        assertThrows(UnsupportedOperationException.class,
                () -> incident.getActivityTimeline().clear());
        assertFalse(incident.getActivityTimeline().isEmpty());
    }

    @Test
    void createsOnlyOneReportBelongingToTheIncident() {
        Incident incident = incident();
        Engineer author = engineer("Alex", "alex@example.com");

        IncidentReport report = incident.createReport(author, "Root cause details");

        assertSame(report, incident.getReport());
        assertSame(incident, report.getCreatedFrom());
        assertSame(author, report.getCreatedBy());
        assertThrows(IllegalStateException.class,
                () -> incident.createReport(author, "Second report"));
        assertSame(report, incident.getReport());
    }

    @Test
    void rejectsInvalidReportCreationWithoutAttachingAReport() {
        Incident incident = incident();
        Engineer author = engineer("Alex", "alex@example.com");

        assertThrows(IllegalArgumentException.class,
                () -> incident.createReport(null, "Root cause details"));
        assertNull(incident.getReport());

        assertThrows(IllegalArgumentException.class,
                () -> incident.createReport(author, " "));
        assertNull(incident.getReport());
    }

    private void assertEventTypes(Incident incident, IncidentEventType... expectedTypes) {
        List<IncidentEventType> actualTypes = incident.getActivityTimeline().stream()
                .map(IncidentEvent::getEventType)
                .toList();
        assertEquals(List.of(expectedTypes), actualTypes);
    }

    private Incident incident() {
        return new Incident(service(), "Payment health checks failed");
    }

    private Service service() {
        return new Service("Payment API", "https://payments.example.com/health");
    }

    private Engineer engineer(String name, String email) {
        return new Engineer(name, "Backend Engineer", email);
    }
}
