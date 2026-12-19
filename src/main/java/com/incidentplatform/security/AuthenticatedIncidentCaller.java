package com.incidentplatform.security;

import com.incidentplatform.application.incident.IncidentCaller;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.OptionalLong;

@Component
class AuthenticatedIncidentCaller implements IncidentCaller {
    @Override
    public OptionalLong currentEngineerId() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof AccountPrincipal principal) {
            return OptionalLong.of(principal.engineerId());
        }
        return OptionalLong.empty();
    }
}
