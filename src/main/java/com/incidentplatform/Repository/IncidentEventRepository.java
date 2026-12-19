package com.incidentplatform.Repository;

import com.incidentplatform.Entity.IncidentEvent;
import com.incidentplatform.application.incident.IncidentEventView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface IncidentEventRepository extends Repository<IncidentEvent, Long> {
    @Query(value = """
            select new com.incidentplatform.application.incident.IncidentEventView(
                event.id, event.eventType, event.createdAt, event.eventDescription, actor.id, actor.engineerName)
            from IncidentEvent event
            left join event.performedBy actor
            where event.incidentFrom.id = :incidentId
            order by event.createdAt asc, event.id asc
            """, countQuery = "select count(event) from IncidentEvent event where event.incidentFrom.id = :incidentId")
    Page<IncidentEventView> findTimeline(@Param("incidentId") long incidentId, Pageable pageable);
}
