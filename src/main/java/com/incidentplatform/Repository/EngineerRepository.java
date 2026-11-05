package com.incidentplatform.Repository;

import com.incidentplatform.Entity.Engineer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface EngineerRepository extends JpaRepository<Engineer, Long> {

    Optional<Engineer> findByEmail(String email);
}
