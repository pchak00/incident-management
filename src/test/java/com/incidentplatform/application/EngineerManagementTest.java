package com.incidentplatform.application;

import com.incidentplatform.Entity.EngineerRole;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Import({PostgresTestConfiguration.class, TrustedIncidentCallerTestConfiguration.class})
class EngineerManagementTest {
    @Autowired EngineerManagement management;
    @Autowired EngineerRepository repository;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    @Autowired TestCaller caller;
    private long adminId;
    private Scope identity;

    @BeforeEach
    void authenticateAdministrator() {
        adminId = caller.persistAdministrator(repository);
        identity = caller.as(adminId);
    }

    @AfterEach
    void cleanUp() {
        identity.close();
        repository.deleteAll();
    }

    @Test
    void normalizesIdentityAndRejectsDuplicatesInApplicationAndDatabase() {
        var engineer = management.register("Alex", "Engineer", "  ALEX@Example.COM  ");

        assertEquals("alex@example.com", engineer.email());
        assertEquals(engineer, management.get(engineer.id()));
        assertTrue(engineer.roles().isEmpty());
        assertEquals(ManagementException.Kind.DUPLICATE_EMAIL, assertThrows(ManagementException.class,
                () -> management.register("Other", "Engineer", " ALeX@example.com ")).kind());
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO engineers (engineer_name, engineer_position, email)
                VALUES ('Other', 'Engineer', 'Alex@EXAMPLE.com')
                """));
    }

    @Test
    void recognizesAnExistingIdentityWithUnicodeCaseMapping() {
        jdbc.update("""
                INSERT INTO engineers (engineer_name, engineer_position, email)
                VALUES ('Alex', 'Engineer', ?)
                """, "\u0130@example.com");

        assertEquals(ManagementException.Kind.DUPLICATE_EMAIL, assertThrows(ManagementException.class,
                () -> management.register("Other", "Engineer", "i\u0307@example.com")).kind());
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO engineers (engineer_name, engineer_position, email)
                VALUES ('Other', 'Engineer', ?)
                """, "i\u0307@example.com"));
    }

    @Test
    void translatesAnActualUniqueIndexRaceToADuplicateConflict() throws Exception {
        var transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var snapshotsReady = new CyclicBarrier(2);
        Callable<String> register = () -> {
            try (var ignoredCaller = caller.as(adminId)) {
                transaction.executeWithoutResult(ignored -> {
                    assertEquals(1L, repository.count());
                    try {
                        snapshotsReady.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(ex);
                    } catch (Exception ex) {
                        throw new AssertionError(ex);
                    }
                    management.register("Alex", "Engineer", "Alex@Example.com");
                });
                return "CREATED";
            } catch (ManagementException ex) {
                return ex.kind().name();
            }
        };

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(register);
            var second = executor.submit(register);
            assertEquals(Set.of("CREATED", "DUPLICATE_EMAIL"),
                    new HashSet<>(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS))));
        }
        assertEquals(2, repository.count());
    }

    @Test
    void replacesRolesAndListsPagedEngineersWithTheirRoles() {
        var alex = management.register("Alex", "Engineer", "alex@example.com");
        var sam = management.register("Sam", "Operator", "sam@example.com");
        var both = Set.of(EngineerRole.ADMIN, EngineerRole.RESPONDER);
        management.replaceRoles(alex.id(), both);
        management.replaceRoles(sam.id(), Set.of(EngineerRole.RESPONDER));

        var page = management.list(PageRequest.of(0, 2, Sort.by("id").descending()));
        assertEquals(List.of(sam.id(), alex.id()), page.getContent().stream().map(EngineerManagement.Details::id).toList());
        assertEquals(both, Set.copyOf(page.getContent().getLast().roles()));

        var invalid = new HashSet<>(Set.of(EngineerRole.RESPONDER));
        invalid.add(null);
        assertEquals(ManagementException.Kind.INVALID_INPUT,
                assertThrows(ManagementException.class, () -> management.replaceRoles(alex.id(), invalid)).kind());
        assertEquals(both, Set.copyOf(management.get(alex.id()).roles()));

        management.replaceRoles(alex.id(), Set.of(EngineerRole.ADMIN));
        assertEquals(List.of(EngineerRole.ADMIN), management.get(alex.id()).roles());
        management.replaceRoles(alex.id(), Set.of());
        assertTrue(management.get(alex.id()).roles().isEmpty());
        assertEquals(ManagementException.Kind.NOT_FOUND, assertThrows(ManagementException.class,
                () -> management.replaceRoles(Long.MAX_VALUE, both)).kind());
    }
}
