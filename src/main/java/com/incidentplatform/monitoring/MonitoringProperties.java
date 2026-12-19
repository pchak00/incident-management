package com.incidentplatform.monitoring;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

@ConfigurationProperties("incident.monitoring")
record MonitoringProperties(@DefaultValue("1s") Duration pollDelay,
                            @DefaultValue("8") int workers,
                            @DefaultValue("2s") Duration connectionTimeout,
                            @DefaultValue("5s") Duration requestDeadline,
                            List<String> allowedEndpoints,
                            List<String> trustedInternalEndpoints) {

    MonitoringProperties {
        validateDuration(pollDelay, Duration.ofSeconds(30), "poll-delay");
        validateDuration(connectionTimeout, Duration.ofSeconds(10), "connection-timeout");
        validateDuration(requestDeadline, Duration.ofSeconds(30), "request-deadline");
        if (workers < 1 || workers > 32) {
            throw new IllegalArgumentException("Monitoring workers must be between 1 and 32.");
        }
        allowedEndpoints = allowedEndpoints == null ? List.of() : List.copyOf(allowedEndpoints);
        trustedInternalEndpoints = trustedInternalEndpoints == null ? List.of() : List.copyOf(trustedInternalEndpoints);
    }

    private static void validateDuration(Duration value, Duration max, String property) {
        if (value.compareTo(Duration.ofMillis(100)) < 0 || value.compareTo(max) > 0) {
            throw new IllegalArgumentException("Monitoring " + property + " must be between 100ms and " + max + ".");
        }
    }

    @Override
    public String toString() {
        return "MonitoringProperties[workers=" + workers + ", pollDelay=" + pollDelay
                + ", connectionTimeout=" + connectionTimeout + ", requestDeadline=" + requestDeadline + "]";
    }
}
