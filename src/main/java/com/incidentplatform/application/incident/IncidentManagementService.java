package com.incidentplatform.application.incident;

import com.incidentplatform.Entity.Incident;
import com.incidentplatform.Repository.IncidentRepository;
import com.incidentplatform.application.ManagementException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class IncidentManagementService {
    private final IncidentRepository incidents;
    private final IncidentAuthorization authorization;
    private final IncidentQueryService queries;

    public IncidentManagementService(IncidentRepository incidents, IncidentAuthorization authorization,
                                     IncidentQueryService queries) {
        this.incidents = incidents;
        this.authorization = authorization;
        this.queries = queries;
    }

    public IncidentView acknowledge(long id) {
        long actorId = authorization.requireCallerId();
        Incident incident = forUpdate(id);
        var actor = authorization.lockResponder(actorId);
        if (!incident.canAcknowledge()) {
            throw ManagementException.conflict("Only an open incident can be acknowledged.");
        }
        incident.acknowledgeIncident(actor);
        return queries.get(id);
    }

    public IncidentView assign(long id, long assigneeId) {
        long actorId = authorization.requireCallerId();
        Incident incident = forUpdate(id);
        var assignment = authorization.lockAssignment(actorId, assigneeId);
        if (!incident.canAssignLead()) {
            throw ManagementException.conflict("Only an acknowledged incident can receive a lead.");
        }
        incident.assignEngineer(assignment.actor(), assignment.assignee());
        return queries.get(id);
    }

    public IncidentView resolve(long id) {
        long actorId = authorization.requireCallerId();
        Incident incident = forUpdate(id);
        var actor = authorization.lockResponder(actorId);
        var lead = incident.getLeadEngineerAssigned();
        if (!IncidentAuthorization.isAdmin(actor) && (lead == null || lead.getId() != actorId)) {
            throw ManagementException.forbidden("Only the assigned lead or an administrator can resolve this incident.");
        }
        if (!incident.canResolve()) {
            throw ManagementException.conflict("Only a working incident can be resolved.");
        }
        incident.resolve(actor);
        return queries.get(id);
    }

    private Incident forUpdate(long id) {
        return incidents.findByIdForUpdate(id).orElseThrow(() -> ManagementException.notFound("Incident"));
    }
}
