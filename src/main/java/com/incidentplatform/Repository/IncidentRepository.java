package com.incidentplatform.Repository;

import com.incidentplatform.Entity.Incident;
import com.incidentplatform.Entity.IncidentStatusType;
import com.incidentplatform.application.incident.IncidentView;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface IncidentRepository extends JpaRepository<Incident, Long> {
    String INCIDENT_VIEW = """
            select new com.incidentplatform.application.incident.IncidentView(
                i.id, i.incidentDescription, i.status, i.createdAt, i.resolvedAt,
                s.id, s.serviceName, s.status, acknowledger.id, acknowledger.engineerName,
                lead.id, lead.engineerName, case when report.id is null then false else true end)
            from Incident i
            join i.serviceAffected s
            left join i.acknowledgedBy acknowledger
            left join i.leadEngineerAssigned lead
            left join i.report report
            """;

    String INCIDENT_FILTERS = """
            where (:status is null or i.status = :status)
              and (:serviceId is null or i.serviceAffected.id = :serviceId)
              and (:unresolvedOnly = false or i.status <> com.incidentplatform.Entity.IncidentStatusType.RESOLVED)
              and (:leadEngineerId is null or i.leadEngineerAssigned.id = :leadEngineerId)
            """;

    @Query(INCIDENT_VIEW + "where i.id = :id")
    Optional<IncidentView> findIncidentView(@Param("id") long id);

    @Query(value = INCIDENT_VIEW + INCIDENT_FILTERS + "order by i.createdAt desc, i.id desc",
            countQuery = "select count(i) from Incident i " + INCIDENT_FILTERS)
    Page<IncidentView> findIncidentViews(@Param("status") IncidentStatusType status,
                                        @Param("serviceId") Long serviceId,
                                        @Param("unresolvedOnly") boolean unresolvedOnly,
                                        @Param("leadEngineerId") Long leadEngineerId, Pageable pageable);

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
