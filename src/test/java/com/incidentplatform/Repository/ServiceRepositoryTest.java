package com.incidentplatform.Repository;

import com.incidentplatform.Entity.HealthStatus;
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

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
@Transactional
class ServiceRepositoryTest {

    @Autowired
    private ServiceRepository serviceRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void savesAndRetrievesService() {
        // Arrange: create a valid domain entity
        Service service = new Service(
                "Payment API",
                "https://payments.example.com/health"
        );

        // Act: persist the entity
        Service saved = serviceRepository.saveAndFlush(service);
        Long id = saved.getId();

        // Remove cached entities to force a database read
        entityManager.clear();

        Service retrieved = serviceRepository.findById(id)
                .orElseThrow();

        // Assert: verify persisted values
        assertNotNull(id);
        assertEquals("Payment API", retrieved.getServiceName());
        assertEquals(
                "https://payments.example.com/health",
                retrieved.getServiceUrl()
        );
        assertTrue(retrieved.isActive());
        assertEquals(HealthStatus.UNKNOWN, retrieved.getStatus());
        assertEquals(0, retrieved.getConsecutiveFailures());
        assertEquals(30, retrieved.getCheckIntervalSeconds());
    }

    @Test
    void findsOnlyActiveServices() {
        Service activeService = new Service(
                "Payment API",
                "https://payments.example.com/health"
        );
        Service inactiveService = new Service(
                "Notification API",
                "https://notifications.example.com/health"
        );
        inactiveService.deactivateService();
        serviceRepository.saveAllAndFlush(List.of(activeService, inactiveService));
        entityManager.clear();

        List<Service> activeServices = serviceRepository.findAllByActiveTrue();

        assertEquals(1, activeServices.size());
        assertEquals(activeService.getId(), activeServices.get(0).getId());
    }

    @Test
    void findsServiceWithPessimisticWriteLock() {
        Service service = serviceRepository.saveAndFlush(new Service(
                "Payment API",
                "https://payments.example.com/health"
        ));
        Long serviceId = service.getId();
        entityManager.clear();

        Service lockedService = serviceRepository.findByIdForUpdate(serviceId)
                .orElseThrow();

        assertEquals(serviceId, lockedService.getId());
        assertEquals(LockModeType.PESSIMISTIC_WRITE, entityManager.getLockMode(lockedService));
    }
}
