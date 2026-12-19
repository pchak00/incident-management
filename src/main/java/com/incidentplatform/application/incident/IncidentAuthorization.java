package com.incidentplatform.application.incident;

import com.incidentplatform.Entity.Engineer;
import com.incidentplatform.Entity.EngineerRole;
import com.incidentplatform.Repository.EngineerRepository;
import com.incidentplatform.application.ManagementException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class IncidentAuthorization {
    private final ObjectProvider<IncidentCaller> callers;
    private final EngineerRepository engineers;

    public IncidentAuthorization(ObjectProvider<IncidentCaller> callers, EngineerRepository engineers) {
        this.callers = callers;
        this.engineers = engineers;
    }

    public long requireCallerId() {
        IncidentCaller caller = callers.getIfAvailable();
        if (caller == null) {
            throw ManagementException.unauthenticated();
        }
        return caller.currentEngineerId().stream().filter(id -> id > 0).findFirst()
                .orElseThrow(ManagementException::unauthenticated);
    }

    Engineer lockResponder(long id) {
        Engineer actor = engineers.findByIdForUpdate(id).orElseThrow(ManagementException::unauthenticated);
        if (!canRespond(actor)) {
            throw ManagementException.forbidden("Incident response requires RESPONDER or ADMIN.");
        }
        return actor;
    }

    public void lockAdministrator() {
        long actorId = requireCallerId();
        Engineer actor = engineers.findByIdForUpdate(actorId).orElseThrow(ManagementException::unauthenticated);
        requireAdministrator(actor);
    }

    public Engineer lockAdministratorAndTarget(long targetId, String resource) {
        long actorId = requireCallerId();
        var locked = engineers.findAllByIdForUpdate(List.of(actorId, targetId));
        Engineer actor = locked.stream().filter(engineer -> engineer.getId() == actorId).findFirst()
                .orElseThrow(ManagementException::unauthenticated);
        requireAdministrator(actor);
        return locked.stream().filter(engineer -> engineer.getId() == targetId).findFirst()
                .orElseThrow(() -> ManagementException.notFound(resource));
    }

    Assignment lockAssignment(long actorId, long assigneeId) {
        // PostgreSQL acquires both Engineer locks in ascending ID order, after the Incident lock.
        var locked = engineers.findAllByIdForUpdate(List.of(actorId, assigneeId));
        Engineer actor = locked.stream().filter(engineer -> engineer.getId() == actorId).findFirst()
                .orElseThrow(ManagementException::unauthenticated);
        if (!isAdmin(actor)) {
            throw ManagementException.forbidden("Assigning a lead requires ADMIN.");
        }

        Engineer assignee = locked.stream().filter(engineer -> engineer.getId() == assigneeId).findFirst()
                .orElseThrow(() -> ManagementException.notFound("Assignee"));
        if (!canRespond(assignee)) {
            throw ManagementException.forbidden("An incident lead must have RESPONDER or ADMIN.");
        }
        return new Assignment(actor, assignee);
    }

    static boolean isAdmin(Engineer engineer) {
        return engineer.getRoles().contains(EngineerRole.ADMIN);
    }

    private static void requireAdministrator(Engineer engineer) {
        if (!isAdmin(engineer)) {
            throw ManagementException.forbidden("This operation requires ADMIN.");
        }
    }

    private static boolean canRespond(Engineer engineer) {
        return isAdmin(engineer) || engineer.getRoles().contains(EngineerRole.RESPONDER);
    }

    record Assignment(Engineer actor, Engineer assignee) {}
}
