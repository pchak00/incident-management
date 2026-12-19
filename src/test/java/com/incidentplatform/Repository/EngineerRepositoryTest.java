package com.incidentplatform.Repository;

import com.incidentplatform.Entity.Engineer;
import com.incidentplatform.Entity.EngineerRole;
import com.incidentplatform.support.PostgresTestConfiguration;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
@Transactional
class EngineerRepositoryTest {

    @Autowired
    private EngineerRepository engineerRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void savesAndRetrievesEngineerWithRolesByEmail() {
        Engineer engineer = new Engineer(
                "Sarah",
                "Backend Engineer",
                "sarah@example.com"
        );
        engineer.addRole(EngineerRole.RESPONDER);
        engineer.addRole(EngineerRole.ADMIN);
        engineerRepository.saveAndFlush(engineer);
        entityManager.clear();

        Engineer retrieved = engineerRepository.findByEmail("sarah@example.com")
                .orElseThrow();

        assertEquals(engineer.getId(), retrieved.getId());
        assertEquals("Sarah", retrieved.getEngineerName());
        assertEquals("Backend Engineer", retrieved.getEngineerPosition());
        assertEquals("sarah@example.com", retrieved.getEmail());
        assertEquals(Set.of(EngineerRole.RESPONDER, EngineerRole.ADMIN), retrieved.getRoles());
    }

    @Test
    void returnsEmptyForUnknownEmail() {
        assertTrue(engineerRepository.findByEmail("unknown@example.com").isEmpty());
    }
}
