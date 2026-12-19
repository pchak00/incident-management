package com.incidentplatform.application.auth;

import com.incidentplatform.Entity.Engineer;
import com.incidentplatform.Entity.EngineerRole;
import com.incidentplatform.Repository.AuthenticationAccountRepository;
import com.incidentplatform.application.ManagementException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Component
public class AdministratorGuard {
    private final JdbcTemplate jdbc;
    private final AuthenticationAccountRepository accounts;

    public AdministratorGuard(JdbcTemplate jdbc, AuthenticationAccountRepository accounts) {
        this.jdbc = jdbc;
        this.accounts = accounts;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean lock() {
        // Write the singleton row as well as locking it so a stale repeatable-read snapshot cannot proceed.
        return Boolean.TRUE.equals(jdbc.queryForObject(
                """
                UPDATE authentication_state SET bootstrap_completed = bootstrap_completed
                WHERE id = 1 RETURNING bootstrap_completed
                """, Boolean.class));
    }

    void markBootstrapped() {
        jdbc.update("UPDATE authentication_state SET bootstrap_completed = true WHERE id = 1");
    }

    public void requireUsableAdministrator(Engineer engineer, Set<EngineerRole> replacement) {
        long id = engineer.getId();
        if (engineer.getRoles().contains(EngineerRole.ADMIN) && !replacement.contains(EngineerRole.ADMIN)
                && accounts.existsById(id) && !accounts.existsOtherAdministrator(id)) {
            throw ManagementException.conflict("At least one administrator with an authentication account is required.");
        }
    }
}
