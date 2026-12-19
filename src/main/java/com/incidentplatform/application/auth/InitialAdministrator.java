package com.incidentplatform.application.auth;

import com.incidentplatform.Entity.AuthenticationAccount;
import com.incidentplatform.Entity.Engineer;
import com.incidentplatform.Entity.EngineerRole;
import com.incidentplatform.Repository.AuthenticationAccountRepository;
import com.incidentplatform.Repository.EngineerRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Component
public class InitialAdministrator {
    private final EngineerRepository engineers;
    private final AuthenticationAccountRepository accounts;
    private final AdministratorGuard guard;
    private final PasswordEncoder passwords;

    public InitialAdministrator(EngineerRepository engineers, AuthenticationAccountRepository accounts,
                                AdministratorGuard guard, PasswordEncoder passwords) {
        this.engineers = engineers;
        this.accounts = accounts;
        this.guard = guard;
        this.passwords = passwords;
    }

    @Transactional
    public void create(Long existingEngineerId, String email, String name, String position, String password) {
        if (guard.lock() || accounts.count() != 0) {
            throw new IllegalStateException("Initial administrator setup is closed. Disable bootstrap configuration.");
        }
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("An explicit bootstrap email is required.");
        }

        String normalized = email.trim().toLowerCase(Locale.ROOT);
        String hash = passwords.encode(password);
        Engineer admin;
        if (existingEngineerId != null) {
            admin = engineers.findByIdForUpdate(existingEngineerId).orElseThrow(InitialAdministrator::identityMismatch);
            if (!admin.getEmail().trim().toLowerCase(Locale.ROOT).equals(normalized)
                    || !admin.getRoles().contains(EngineerRole.ADMIN)) {
                throw identityMismatch();
            }
        } else {
            if (engineers.existsByEmailIdentity(normalized)) {
                throw identityMismatch();
            }
            admin = new Engineer(name, position, normalized);
            admin.addRole(EngineerRole.ADMIN);
            engineers.save(admin);
        }

        accounts.save(new AuthenticationAccount(admin, hash));
        guard.markBootstrapped();
    }

    private static IllegalStateException identityMismatch() {
        return new IllegalStateException("To link an existing engineer, specify their ID and matching email "
                + "and confirm that the engineer already holds ADMIN.");
    }
}
