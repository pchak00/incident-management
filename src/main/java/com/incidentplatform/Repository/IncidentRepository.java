package com.incidentplatform.Repository;

import com.incidentplatform.Entity.Incident;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface IncidentRepository extends JpaRepository<Incident, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select incident from Incident incident where incident.id = :id")
    Optional<Incident> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select incident
            from Incident incident
            where incident.serviceAffected.id = :serviceId
              and incident.status in (
                  com.incidentplatform.Entity.IncidentStatusType.OPEN,
                  com.incidentplatform.Entity.IncidentStatusType.ACKNOWLEDGED,
                  com.incidentplatform.Entity.IncidentStatusType.WORKING
              )
            """)
    Optional<Incident> findUnresolvedByServiceIdForUpdate(@Param("serviceId") Long serviceId);

    List<Incident> findAllByServiceAffectedIdOrderByCreatedAtDesc(Long serviceId);
}
