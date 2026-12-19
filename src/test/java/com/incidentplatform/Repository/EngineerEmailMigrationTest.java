package com.incidentplatform.Repository;

import com.incidentplatform.support.PostgresTestConfiguration;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
class EngineerEmailMigrationTest {
    private static final String LEGACY_SCHEMA = "legacy_email_test";

    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;

    @Test
    void refusesToMergeLegacyIdentitiesThatOnlyDifferByCase() {
        Flyway.configure().dataSource(dataSource).schemas(LEGACY_SCHEMA).target("1").load().migrate();
        jdbc.update("""
                INSERT INTO legacy_email_test.engineers (engineer_name, engineer_position, email)
                VALUES ('Alex', 'Engineer', 'alex@example.com'), ('Other Alex', 'Engineer', 'ALEX@example.com')
                """);

        var upgrade = Flyway.configure().dataSource(dataSource).schemas(LEGACY_SCHEMA).load();
        assertThrows(FlywayException.class, upgrade::migrate);
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM legacy_email_test.engineers", Integer.class));
        assertEquals("1", upgrade.info().current().getVersion().getVersion());
    }
}
