package com.incidentplatform.Repository;

import com.incidentplatform.Entity.Engineer;
import com.incidentplatform.Entity.Incident;
import com.incidentplatform.Entity.IncidentEventType;
import com.incidentplatform.Entity.IncidentStatusType;
import com.incidentplatform.Entity.Service;
import com.incidentplatform.support.PostgresTestConfiguration;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
@Transactional
class IncidentRepositoryTest {

    @Autowired
    private IncidentRepository incidentRepository;

    @Autowired
    private ServiceRepository serviceRepository;

    @Autowired
    private EngineerRepository engineerRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void savesIncidentWithItsCreatedEvent() {
        Service service = persistedService();
        Incident incident = incidentRepository.saveAndFlush(
                new Incident(service, "Payment health checks failed")
        );
        Long incidentId = incident.getId();
        entityManager.clear();

        Incident retrieved = incidentRepository.findById(incidentId)
                .orElseThrow();

        assertEquals(IncidentStatusType.OPEN, retrieved.getStatus());
        assertEquals(service.getId(), retrieved.getServiceAffected().getId());
        assertEquals(1, retrieved.getActivityTimeline().size());
        assertNotNull(retrieved.getActivityTimeline().get(0).getId());
        assertEquals(IncidentEventType.CREATED, retrieved.getActivityTimeline().get(0).getEventType());
        assertNull(retrieved.getActivityTimeline().get(0).getPerformedBy());
    }

    @Test
    void findsIncidentByIdWithPessimisticWriteLock() {
        Incident incident = incidentRepository.saveAndFlush(
                new Incident(persistedService(), "Payment health checks failed")
        );
        Long incidentId = incident.getId();
        entityManager.clear();

        Incident lockedIncident = incidentRepository.findByIdForUpdate(incidentId)
                .orElseThrow();

        assertEquals(incidentId, lockedIncident.getId());
        assertEquals(LockModeType.PESSIMISTIC_WRITE, entityManager.getLockMode(lockedIncident));
    }

    @Test
    void findsAndLocksOnlyAnUnresolvedIncidentForService() {
        Service service = persistedService();
        Engineer engineer = persistedEngineer();
        Incident resolvedIncident = new Incident(service, "Previous payment outage");
        resolvedIncident.acknowledgeIncident(engineer);
        resolvedIncident.assignEngineer(engineer, engineer);
        resolvedIncident.resolve(engineer);
        incidentRepository.saveAndFlush(resolvedIncident);
        entityManager.clear();

        assertTrue(incidentRepository.findUnresolvedByServiceIdForUpdate(service.getId()).isEmpty());

        Service managedService = serviceRepository.findById(service.getId()).orElseThrow();
        Incident openIncident = incidentRepository.saveAndFlush(
                new Incident(managedService, "Current payment outage")
        );
        Long openIncidentId = openIncident.getId();
        entityManager.clear();

        Incident unresolvedIncident = incidentRepository
                .findUnresolvedByServiceIdForUpdate(service.getId())
                .orElseThrow();

        assertEquals(openIncidentId, unresolvedIncident.getId());
        assertEquals(IncidentStatusType.OPEN, unresolvedIncident.getStatus());
        assertEquals(LockModeType.PESSIMISTIC_WRITE, entityManager.getLockMode(unresolvedIncident));
    }

    @Test
    void findsServiceIncidentHistoryNewestFirst() {
        Service service = persistedService();
        Engineer engineer = persistedEngineer();
        Incident firstIncident = resolvedIncident(service, engineer, "First payment outage");
        Incident secondIncident = resolvedIncident(service, engineer, "Second payment outage");
        Long firstIncidentId = firstIncident.getId();
        Long secondIncidentId = secondIncident.getId();
        entityManager.clear();

        List<Incident> history = incidentRepository
                .findAllByServiceAffectedIdOrderByCreatedAtDesc(service.getId());

        assertEquals(List.of(secondIncidentId, firstIncidentId),
                history.stream().map(Incident::getId).toList());
    }

    private Incident resolvedIncident(Service service, Engineer engineer, String description) {
        Incident incident = new Incident(service, description);
        incident.acknowledgeIncident(engineer);
        incident.assignEngineer(engineer, engineer);
        incident.resolve(engineer);
        return incidentRepository.saveAndFlush(incident);
    }

    private Service persistedService() {
        return serviceRepository.saveAndFlush(new Service(
                "Payment API",
                "https://payments.example.com/health"
        ));
    }

    private Engineer persistedEngineer() {
        return engineerRepository.saveAndFlush(new Engineer(
                "Sarah",
                "Backend Engineer",
                "sarah@example.com"
        ));
    }
}
