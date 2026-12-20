package com.incidentplatform.application.auth;

import com.incidentplatform.Entity.AuthenticationAccount;
import com.incidentplatform.Repository.AuthenticationAccountRepository;
import com.incidentplatform.Repository.EngineerRepository;
import com.incidentplatform.application.ManagementException;
import com.incidentplatform.application.incident.IncidentAuthorization;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

@Component
@Transactional
public class AccountManagement {
    private final AuthenticationAccountRepository accounts;
    private final EngineerRepository engineers;
    private final IncidentAuthorization authorization;
    private final AdministratorGuard guard;
    private final PasswordEncoder passwords;

    public AccountManagement(AuthenticationAccountRepository accounts, EngineerRepository engineers,
                             IncidentAuthorization authorization, AdministratorGuard guard, PasswordEncoder passwords) {
        this.accounts = accounts;
        this.engineers = engineers;
        this.authorization = authorization;
        this.guard = guard;
        this.passwords = passwords;
    }

    @Transactional(readOnly = true)
    public Set<Long> provisionedEngineerIds(List<Long> engineerIds) {
        return engineerIds.isEmpty() ? Set.of() : Set.copyOf(accounts.findProvisionedEngineerIds(engineerIds));
    }

    public void provision(long id, String password) {
        authorization.requireCallerId();
        guard.lock();
        var engineer = authorization.lockAdministratorAndTarget(id, "Engineer");
        if (accounts.existsById(id)) {
            throw ManagementException.conflict("This engineer already has an authentication account.");
        }
        accounts.save(new AuthenticationAccount(engineer, passwords.encode(password)));
    }

    public void resetPassword(long id, String password) {
        authorization.lockAdministratorAndTarget(id, "Engineer");
        var account = accounts.findById(id).orElseThrow(() -> ManagementException.notFound("Authentication account"));
        account.replacePasswordHash(passwords.encode(password));
    }

    public void changePassword(String currentPassword, String newPassword) {
        long id = authorization.requireCallerId();
        engineers.findByIdForUpdate(id).orElseThrow(ManagementException::unauthenticated);
        var account = accounts.findById(id).orElseThrow(ManagementException::unauthenticated);
        if (!passwords.matches(currentPassword, account.passwordHash())) {
            throw ManagementException.unauthenticated();
        }
        account.replacePasswordHash(passwords.encode(newPassword));
    }
}
