package com.incidentplatform.application.monitoring;

import com.incidentplatform.Entity.HealthStatus;
import com.incidentplatform.Entity.Incident;
import com.incidentplatform.Entity.Service;
import com.incidentplatform.Repository.IncidentRepository;
import com.incidentplatform.Repository.ServiceRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class HealthCheckResultProcessor {
    public enum Outcome { APPLIED, INCIDENT_CREATED, STALE, SKIPPED }

    private final ServiceRepository services;
    private final IncidentRepository incidents;

    public HealthCheckResultProcessor(ServiceRepository services, IncidentRepository incidents) {
        this.services = services;
        this.incidents = incidents;
    }

    @Transactional
    public Outcome process(CheckSnapshot snapshot, HealthCheckResult result) {
        if (!result.isObservation()) {
            return Outcome.SKIPPED;
        }

        Service service = services.findByIdForUpdate(snapshot.serviceId()).orElse(null);
        if (service == null || !service.isActive() || service.getMonitoringRevision() != snapshot.revision()
                || !service.getServiceUrl().equals(snapshot.url())) {
            return Outcome.STALE;
        }

        HealthStatus previous = service.getStatus();
        if (result == HealthCheckResult.SUCCESS) {
            service.recordSuccessfulCheck();
            if (previous == HealthStatus.UNHEALTHY) {
                incidents.findUnresolvedByServiceIdForUpdate(service.getId())
                        .ifPresent(Incident::recordServiceRecovery);
            }
        } else {
            service.recordFailedCheck();
            if (previous != HealthStatus.UNHEALTHY && service.getStatus() == HealthStatus.UNHEALTHY) {
                return recordOutage(service);
            }
        }
        return Outcome.APPLIED;
    }

    private Outcome recordOutage(Service service) {
        var unresolved = incidents.findUnresolvedByServiceIdForUpdate(service.getId());
        if (unresolved.isPresent()) {
            unresolved.get().recordServiceOutage();
            return Outcome.APPLIED;
        }
        incidents.save(new Incident(service, "Health check failures for monitored service " + service.getId()));
        return Outcome.INCIDENT_CREATED;
    }
}
