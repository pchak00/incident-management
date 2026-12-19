package com.incidentplatform.Repository;

import com.incidentplatform.Entity.HealthStatus;
import com.incidentplatform.Entity.Service;
import com.incidentplatform.application.monitoring.CheckSnapshot;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ServiceRepository extends JpaRepository<Service, Long> {

    List<Service> findAllByActiveTrue();

    @Query("""
            select new com.incidentplatform.application.monitoring.CheckSnapshot(
                service.id, service.serviceUrl, service.monitoringRevision, service.checkIntervalSeconds)
            from Service service where service.active = true
            """)
    List<CheckSnapshot> findActiveCheckSnapshots();

    @Query("""
            select new com.incidentplatform.application.monitoring.CheckSnapshot(
                service.id, service.serviceUrl, service.monitoringRevision, service.checkIntervalSeconds)
            from Service service where service.id = :id and service.active = true
            """)
    Optional<CheckSnapshot> findActiveCheckSnapshot(@Param("id") long id);

    @Query("""
            select service from Service service
            where (:active is null or service.active = :active)
              and (:status is null or service.status = :status)
            """)
    Page<Service> findByFilters(@Param("active") Boolean active, @Param("status") HealthStatus status,
                                Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select service from Service service where service.id = :id")
    Optional<Service> findByIdForUpdate(@Param("id") Long id);
}
