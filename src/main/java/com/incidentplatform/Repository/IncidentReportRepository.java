package com.incidentplatform.Repository;

import com.incidentplatform.Entity.IncidentReport;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface IncidentReportRepository extends Repository<IncidentReport, Long> {
    @Query("""
            select report from IncidentReport report
            join fetch report.createdBy
            where report.createdFrom.id = :incidentId
            """)
    Optional<IncidentReport> findReport(@Param("incidentId") long incidentId);
}
