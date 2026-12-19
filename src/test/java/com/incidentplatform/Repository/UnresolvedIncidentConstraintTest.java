package com.incidentplatform.Repository;

import com.incidentplatform.support.PostgresTestConfiguration;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
class UnresolvedIncidentConstraintTest {
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;

    @Test
    @Transactional
    void databaseRejectsASecondUnresolvedIncidentWithoutAnyApplicationLock() {
        long service = insertService("public");
        insertOpen("public", service);
        assertThatThrownBy(() -> insertOpen("public", service))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("incidents_one_unresolved_per_service_uidx");
    }

    @Test
    void migrationRefusesLegacyDuplicatesAndPreservesBothIncidents() {
        String schema = "legacy_incident_test";
        Flyway.configure().dataSource(dataSource).schemas(schema).target("3").load().migrate();
        long service = insertService(schema);
        insertOpen(schema, service);
        insertOpen(schema, service);

        var migration = Flyway.configure().dataSource(dataSource).schemas(schema).load();
        assertThatThrownBy(migration::migrate).isInstanceOf(FlywayException.class)
                .hasMessageContaining("Multiple unresolved incidents");
        assertThat(migration.info().current().getVersion().getVersion()).isEqualTo("3");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM legacy_incident_test.incidents", Integer.class))
                .isEqualTo(2);
    }

    private long insertService(String schema) {
        return jdbc.queryForObject("""
                INSERT INTO %s.monitored_services (service_name, service_url, active, status,
                                                  consecutive_failures, check_interval_seconds)
                VALUES ('Test', 'https://example.org/health', true, 'UNKNOWN', 0, 30)
                RETURNING id
                """.formatted(schema), Long.class);
    }

    private void insertOpen(String schema, long service) {
        jdbc.update("""
                INSERT INTO %s.incidents (service_id, created_at, incident_description, status)
                VALUES (?, now(), 'Test outage', 'OPEN')
                """.formatted(schema), service);
    }
}
