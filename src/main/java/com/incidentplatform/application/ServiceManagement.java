package com.incidentplatform.application;

import com.incidentplatform.Entity.HealthStatus;
import com.incidentplatform.Entity.Service;
import com.incidentplatform.Repository.ServiceRepository;
import com.incidentplatform.application.incident.IncidentAuthorization;
import com.incidentplatform.application.monitoring.ServiceReactivated;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional(readOnly = true)
public class ServiceManagement {
    private final ServiceRepository services;
    private final ApplicationEventPublisher events;
    private final IncidentAuthorization authorization;

    public ServiceManagement(ServiceRepository services, ApplicationEventPublisher events,
                             IncidentAuthorization authorization) {
        this.services = services;
        this.events = events;
        this.authorization = authorization;
    }

    @Transactional
    public Details register(String name, String url, Integer interval) {
        authorization.lockAdministrator();
        Service service;
        try {
            service = interval == null ? new Service(name, url) : new Service(name, url, interval);
        } catch (IllegalArgumentException ex) {
            throw ManagementException.invalidInput(ex.getMessage());
        }
        return details(services.save(service));
    }

    public Details get(long id) {
        return services.findById(id).map(ServiceManagement::details)
                .orElseThrow(() -> ManagementException.notFound("Service"));
    }

    public Page<Details> list(Boolean active, HealthStatus status, Pageable pageable) {
        return services.findByFilters(active, status, pageable).map(ServiceManagement::details);
    }

    @Transactional
    public Details update(long id, String name, String url, Integer interval) {
        Service service = forUpdate(id);
        try {
            if (name != null) {
                service.rename(name);
            }
            if (url != null) {
                service.changeUrl(url);
            }
            if (interval != null) {
                service.changeCheckInterval(interval);
            }
        } catch (IllegalArgumentException ex) {
            throw ManagementException.invalidInput(ex.getMessage());
        }
        return details(service);
    }

    @Transactional
    public Details activate(long id) {
        Service service = forUpdate(id);
        boolean reactivated = !service.isActive();
        service.activateService();
        if (reactivated) {
            events.publishEvent(new ServiceReactivated(id, service.getMonitoringRevision()));
        }
        return details(service);
    }

    @Transactional
    public Details deactivate(long id) {
        Service service = forUpdate(id);
        service.deactivateService();
        return details(service);
    }

    private Service forUpdate(long id) {
        authorization.requireCallerId();
        Service service = services.findByIdForUpdate(id)
                .orElseThrow(() -> ManagementException.notFound("Service"));
        authorization.lockAdministrator();
        return service;
    }

    private static Details details(Service service) {
        return new Details(service.getId(), service.getServiceName(), service.getServiceUrl(),
                service.isActive(), service.getStatus(), service.getConsecutiveFailures(),
                service.getCheckIntervalSeconds());
    }

    public record Details(long id, String serviceName, String serviceUrl, boolean active,
                          HealthStatus status, int consecutiveFailures, int checkIntervalSeconds) {}
}
