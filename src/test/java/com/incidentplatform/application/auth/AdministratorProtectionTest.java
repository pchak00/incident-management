package com.incidentplatform.application.auth;

import com.incidentplatform.Entity.Engineer;
import com.incidentplatform.Entity.EngineerRole;
import com.incidentplatform.Repository.AuthenticationAccountRepository;
import com.incidentplatform.Repository.EngineerRepository;
import com.incidentplatform.Repository.ServiceRepository;
import com.incidentplatform.application.EngineerManagement;
import com.incidentplatform.application.ManagementException;
import com.incidentplatform.application.ServiceManagement;
import com.incidentplatform.support.PostgresTestConfiguration;
import com.incidentplatform.support.TestAccounts;
import com.incidentplatform.support.TrustedIncidentCallerTestConfiguration;
import com.incidentplatform.support.TrustedIncidentCallerTestConfiguration.TestCaller;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import({PostgresTestConfiguration.class, TestAccounts.class, TrustedIncidentCallerTestConfiguration.class})
class AdministratorProtectionTest {
    @Autowired InitialAdministrator bootstrap;
    @Autowired EngineerRepository engineers;
    @Autowired AuthenticationAccountRepository accounts;
    @Autowired PasswordEncoder passwords;
    @Autowired EngineerManagement management;
    @Autowired ServiceManagement serviceManagement;
    @Autowired ServiceRepository services;
    @Autowired AccountManagement accountManagement;
    @Autowired TestAccounts.Fixtures fixtures;
    @Autowired TestCaller caller;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void clearIsolatedDatabase() {
        services.deleteAll();
        accounts.deleteAll();
        engineers.deleteAll();
        jdbc.update("UPDATE authentication_state SET bootstrap_completed = false WHERE id = 1");
    }

    @Test
    void bootstrapsFreshDatabaseOnceWithoutReplacingCredentials() {
        String secret = UUID.randomUUID().toString();
        bootstrap.create(null, "  OWNER@Example.Org  ", "Owner", "Operator", secret);

        var account = accounts.findByEmailIdentity("owner@example.org").orElseThrow();
        assertThat(passwords.matches(secret, account.passwordHash())).isTrue();
        assertThat(management.get(account.getEngineerId()).roles()).containsExactly(EngineerRole.ADMIN);
        assertThatThrownBy(() -> bootstrap.create(account.getEngineerId(), "owner@example.org", null, null,
                UUID.randomUUID().toString())).isInstanceOf(IllegalStateException.class);
        assertThat(accounts.count()).isEqualTo(1);
        assertThat(passwords.matches(secret, accounts.findById(account.getEngineerId()).orElseThrow().passwordHash())).isTrue();
    }

    @Test
    void requiresExplicitMatchingIdentityAndAnExistingAdministratorRole() {
        var engineer = engineers.saveAndFlush(new Engineer("Legacy", "Operator", "existing@example.org"));
        long id = engineer.getId();
        String password = UUID.randomUUID().toString();

        assertThatThrownBy(() -> bootstrap.create(null, "existing@example.org", "Existing", "Operator", password))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> bootstrap.create(id, "existing@example.org", null, null, password))
                .isInstanceOf(IllegalStateException.class);
        assertThat(accounts.count()).isZero();
        assertThat(management.get(id).roles()).isEmpty();

        engineer.addRole(EngineerRole.ADMIN);
        engineers.saveAndFlush(engineer);
        assertThatThrownBy(() -> bootstrap.create(id, "wrong@example.org", null, null, password))
                .isInstanceOf(IllegalStateException.class);
        bootstrap.create(id, "EXISTING@example.org", null, null, password);
        assertThat(accounts.existsById(id)).isTrue();
        assertThat(engineers.count()).isEqualTo(1);
    }

    @Test
    void simultaneousBootstrapAttemptsCreateOneAccount() throws Exception {
        var outcomes = race(() -> tryBootstrap("First"), () -> tryBootstrap("Second"));
        assertThat(outcomes).containsExactlyInAnyOrder("created", "closed");
        assertThat(accounts.count()).isEqualTo(1);
        assertThat(engineers.count()).isEqualTo(1);
    }

    @Test
    void administratorWithoutAnAccountDoesNotPreventLockoutProtection() {
        var first = fixtures.create("Admin", EngineerRole.ADMIN);
        var unprovisioned = new Engineer("Unprovisioned", "Operator", "other-admin@example.org");
        unprovisioned.addRole(EngineerRole.ADMIN);
        engineers.save(unprovisioned);
        try (var ignored = caller.as(first.id())) {
            assertThatThrownBy(() -> management.replaceRoles(first.id(), Set.of(EngineerRole.RESPONDER)))
                    .isInstanceOfSatisfying(ManagementException.class,
                            ex -> assertThat(ex.kind()).isEqualTo(ManagementException.Kind.CONFLICT));
        }
        assertThat(management.get(first.id()).roles()).containsExactly(EngineerRole.ADMIN);
    }

    @Test
    void concurrentSelfDemotionsLeaveOneUsableAdministrator() throws Exception {
        var first = fixtures.create("First", EngineerRole.ADMIN);
        var second = fixtures.create("Second", EngineerRole.ADMIN);
        var outcomes = race(() -> demote(first.id()), () -> demote(second.id()));
        assertThat(outcomes).containsExactlyInAnyOrder("changed", "CONFLICT");
        assertThat(List.of(management.get(first.id()), management.get(second.id())).stream()
                .filter(engineer -> engineer.roles().contains(EngineerRole.ADMIN))).hasSize(1);
        assertThat(accounts.count()).isEqualTo(2);
    }

    @Test
    void transactionalWritesRejectRespondersEvenWithoutAnHttpFilter() {
        var admin = fixtures.create("Admin", EngineerRole.ADMIN);
        var responder = fixtures.create("Responder", EngineerRole.RESPONDER);
        long targetId;
        long serviceId;
        try (var ignored = caller.as(admin.id())) {
            targetId = management.register("Unprovisioned", "Operator", "candidate@example.org").id();
            serviceId = serviceManagement.register("Payments", "https://example.org/health", null).id();
        }
        try (var ignored = caller.as(responder.id())) {
            assertForbidden(() -> management.register("Other", "Operator", "other@example.org"));
            assertForbidden(() -> management.replaceRoles(responder.id(), Set.of(EngineerRole.ADMIN)));
            assertForbidden(() -> serviceManagement.register("Other", "https://example.org/other", null));
            assertForbidden(() -> serviceManagement.deactivate(serviceId));
            assertForbidden(() -> accountManagement.provision(targetId, UUID.randomUUID().toString()));
            assertForbidden(() -> accountManagement.resetPassword(admin.id(), UUID.randomUUID().toString()));
        }
        assertThat(serviceManagement.get(serviceId).active()).isTrue();
        assertThat(accounts.existsById(targetId)).isFalse();
    }

    private static void assertForbidden(org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(ManagementException.class,
                ex -> assertThat(ex.kind()).isEqualTo(ManagementException.Kind.FORBIDDEN));
    }

    private String tryBootstrap(String name) {
        try {
            bootstrap.create(null, name + "@example.org", name, "Operator", UUID.randomUUID().toString());
            return "created";
        } catch (IllegalStateException ex) {
            return "closed";
        }
    }

    private String demote(long id) {
        try (var ignored = caller.as(id)) {
            management.replaceRoles(id, Set.of(EngineerRole.RESPONDER));
            return "changed";
        } catch (ManagementException ex) {
            return ex.kind().name();
        }
    }

    private static List<String> race(Callable<String> first, Callable<String> second) throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var left = executor.submit(() -> { barrier.await(5, TimeUnit.SECONDS); return first.call(); });
            var right = executor.submit(() -> { barrier.await(5, TimeUnit.SECONDS); return second.call(); });
            return List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS));
        }
    }
}
