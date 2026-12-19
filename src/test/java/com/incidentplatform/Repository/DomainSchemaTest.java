package com.incidentplatform.Repository;

import com.incidentplatform.Entity.Engineer;
import com.incidentplatform.Entity.AuthenticationAccount;
import com.incidentplatform.Entity.Incident;
import com.incidentplatform.Entity.Service;
import com.incidentplatform.support.PostgresTestConfiguration;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
@Transactional
class DomainSchemaTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entityManager;
    @Autowired ServiceRepository services;
    @Autowired EngineerRepository engineers;
    @Autowired IncidentRepository incidents;
    @Autowired AuthenticationAccountRepository accounts;

    @Test
    void migratesAccountOwnershipAndRoundTripsCredentialRevisions() {
        var engineer = engineers.save(new Engineer("Operator", "Engineer", "operator@example.com"));
        String firstHash = "$2a$10$" + "A".repeat(53);
        String secondHash = "$2a$10$" + "B".repeat(53);
        var account = accounts.saveAndFlush(new AuthenticationAccount(engineer, firstHash));
        assertEquals(engineer.getId(), account.getEngineerId());
        assertEquals(0L, account.credentialRevision());
        account.replacePasswordHash(secondHash);
        accounts.flush();
        entityManager.clear();

        var stored = accounts.findByEmailIdentity("OPERATOR@example.com").orElseThrow();
        assertEquals(engineer.getId(), stored.getEngineerId());
        assertEquals(1L, stored.credentialRevision());
        assertEquals(secondHash, stored.passwordHash());
        assertEquals(false, jdbc.queryForObject(
                "SELECT bootstrap_completed FROM authentication_state WHERE id = 1", Boolean.class));
    }

    @Test
    void validatesTheMigratedSchemaAndRoundTripsReportContent() {
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success
                """, Integer.class));
        Service service = services.save(new Service("Payments", "https://example.com/health"));
        Engineer author = engineers.save(new Engineer("Alex", "Engineer", "alex@example.com"));
        Incident incident = new Incident(service, "Payments unavailable");
        incident.createReport(author, "Root cause analysis");
        Long id = incidents.saveAndFlush(incident).getId();

        entityManager.clear();

        var report = incidents.findById(id).orElseThrow().getReport();
        assertEquals("Root cause analysis", report.getReport());
        assertEquals(author.getId(), report.getCreatedBy().getId());
    }

    @Test
    void databaseRejectsInconsistentHealth() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO monitored_services (service_name, service_url, active, status,
                                                consecutive_failures, check_interval_seconds)
                VALUES ('Payments', 'https://example.com/health', true, 'HEALTHY', 3, 30)
                """));
    }
}
