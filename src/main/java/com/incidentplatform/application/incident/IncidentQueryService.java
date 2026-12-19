package com.incidentplatform.application.incident;

import com.incidentplatform.Entity.IncidentStatusType;
import com.incidentplatform.Repository.IncidentEventRepository;
import com.incidentplatform.Repository.IncidentRepository;
import com.incidentplatform.application.ManagementException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional(readOnly = true)
public class IncidentQueryService {
    private final IncidentRepository incidents;
    private final IncidentEventRepository events;

    public IncidentQueryService(IncidentRepository incidents, IncidentEventRepository events) {
        this.incidents = incidents;
        this.events = events;
    }

    public Page<IncidentView> list(IncidentStatusType status, Long serviceId, boolean unresolvedOnly,
                                   Long leadEngineerId, int page, int size) {
        return incidents.findIncidentViews(status, serviceId, unresolvedOnly, leadEngineerId, pageRequest(page, size));
    }

    public IncidentView get(long id) {
        return incidents.findIncidentView(id).orElseThrow(() -> ManagementException.notFound("Incident"));
    }

    public Page<IncidentEventView> timeline(long id, int page, int size) {
        if (!incidents.existsById(id)) {
            throw ManagementException.notFound("Incident");
        }
        return events.findTimeline(id, pageRequest(page, size));
    }

    private static PageRequest pageRequest(int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw ManagementException.invalidInput("Page must be nonnegative, size must be between 1 and 100, "
                    + "and the offset must fit in the supported range.");
        }
        return PageRequest.of(page, size);
    }
}
