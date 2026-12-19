package com.incidentplatform.application;

import com.incidentplatform.Entity.HealthStatus;
import com.incidentplatform.Repository.ServiceRepository;
import com.incidentplatform.Repository.EngineerRepository;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Import({PostgresTestConfiguration.class, TrustedIncidentCallerTestConfiguration.class})
class ServiceManagementTest {
    @Autowired ServiceManagement management;
    @Autowired ServiceRepository repository;
    @Autowired EngineerRepository engineers;
    @Autowired TransactionTemplate transaction;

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
        repository.deleteAll();
        engineers.deleteById(adminId);
    }

    @Test
    void registersWithDefaultAndCustomIntervalsAndFiltersPages() {
        var first = management.register("Payments", "https://example.com/health", null);
        var second = management.register("Payments", "https://example.com/health", 45);
        management.deactivate(first.id());

        assertEquals(30, first.checkIntervalSeconds());
        assertEquals(45, second.checkIntervalSeconds());
        assertEquals(HealthStatus.UNKNOWN, second.status());
        assertEquals(0, second.consecutiveFailures());
        assertTrue(second.active());
        var pageable = PageRequest.of(0, 1, Sort.by("id"));
        assertEquals(2, management.list(null, null, pageable).getTotalElements());
        var filtered = management.list(true, HealthStatus.UNKNOWN, pageable);
        assertEquals(1, filtered.getTotalElements());
        assertEquals(second, filtered.getContent().getFirst());
    }

    @Test
    void updatesConfigurationAndPreservesHealthEvidenceAcrossActivationChanges() {
        long id = management.register("Payments", "https://example.com/health", null).id();
        transaction.executeWithoutResult(ignored -> repository.findByIdForUpdate(id).orElseThrow().recordFailedCheck());

        management.deactivate(id);
        assertFalse(management.deactivate(id).active());
        var changed = management.update(id, "Checkout", null, 60);
        assertEquals("Checkout", changed.serviceName());
        assertEquals(60, changed.checkIntervalSeconds());
        management.activate(id);
        assertTrue(management.activate(id).active());
        assertEquals(1, management.get(id).consecutiveFailures());
        assertEquals(HealthStatus.UNKNOWN, management.get(id).status());

        var newEndpoint = management.update(id, null, "https://example.org/health", null);
        assertEquals("https://example.org/health", newEndpoint.serviceUrl());
        assertEquals(0, newEndpoint.consecutiveFailures());
        assertEquals(HealthStatus.UNKNOWN, newEndpoint.status());
    }

    @Test
    void rollsBackPartialUpdatesAndRejectsMissingResources() {
        var original = management.register("Payments", "https://example.com/health", null);

        assertEquals(ManagementException.Kind.INVALID_INPUT, assertThrows(ManagementException.class,
                () -> management.update(original.id(), "Checkout", "ftp://example.com/health", 60)).kind());
        assertEquals(original, management.get(original.id()));

        assertEquals(ManagementException.Kind.NOT_FOUND,
                assertThrows(ManagementException.class, () -> management.activate(Long.MAX_VALUE)).kind());
    }
}
