package com.incidentplatform.application;

import com.incidentplatform.Entity.Engineer;
import com.incidentplatform.Entity.EngineerRole;
import com.incidentplatform.Repository.EngineerRepository;
import com.incidentplatform.application.auth.AdministratorGuard;
import com.incidentplatform.application.incident.IncidentAuthorization;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@Transactional(readOnly = true)
public class EngineerManagement {
    private final EngineerRepository engineers;
    private final AdministratorGuard guard;
    private final IncidentAuthorization authorization;

    public EngineerManagement(EngineerRepository engineers, AdministratorGuard guard, IncidentAuthorization authorization) {
        this.engineers = engineers;
        this.guard = guard;
        this.authorization = authorization;
    }

    @Transactional
    public Details register(String name, String position, String email) {
        authorization.lockAdministrator();
        Engineer engineer;
        try {
            engineer = new Engineer(name, position, email);
        } catch (IllegalArgumentException ex) {
            throw ManagementException.invalidInput(ex.getMessage());
        }

        if (engineers.existsByEmailIdentity(engineer.getEmail())) {
            throw ManagementException.duplicateEmail();
        }

        try {
            return details(engineers.saveAndFlush(engineer));
        } catch (DataIntegrityViolationException ex) {
            if (ex.getCause() instanceof ConstraintViolationException violation
                    && "23505".equals(violation.getSQLState())
                    && "engineers_email_identity_uidx".equals(violation.getConstraintName())) {
                throw ManagementException.duplicateEmail();
            }
            throw ex;
        }
    }

    public Details get(long id) {
        return engineers.findById(id).map(EngineerManagement::details)
                .orElseThrow(() -> ManagementException.notFound("Engineer"));
    }

    public Page<Details> list(Pageable pageable) {
        Page<Engineer> page = engineers.findAll(pageable);
        if (page.isEmpty()) {
            return page.map(EngineerManagement::details);
        }

        List<Long> ids = page.getContent().stream().map(Engineer::getId).toList();
        Map<Long, Engineer> loaded = engineers.findWithRolesByIdIn(ids).stream()
                .collect(Collectors.toMap(Engineer::getId, Function.identity()));
        return page.map(engineer -> details(loaded.get(engineer.getId())));
    }

    @Transactional
    public Details replaceRoles(long id, Set<EngineerRole> roles) {
        authorization.requireCallerId();
        guard.lock();
        Engineer engineer = authorization.lockAdministratorAndTarget(id, "Engineer");
        if (roles != null) {
            guard.requireUsableAdministrator(engineer, roles);
        }
        try {
            engineer.replaceRoles(roles);
        } catch (IllegalArgumentException ex) {
            throw ManagementException.invalidInput(ex.getMessage());
        }
        return details(engineer);
    }

    private static Details details(Engineer engineer) {
        return new Details(engineer.getId(), engineer.getEngineerName(), engineer.getEngineerPosition(),
                engineer.getEmail(), engineer.getRoles().stream().sorted().toList());
    }

    public record Details(long id, String engineerName, String engineerPosition, String email,
                          List<EngineerRole> roles) {}
}
