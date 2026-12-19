package com.incidentplatform.application.monitoring;

public enum HealthCheckResult {
    SUCCESS(true),
    HTTP_STATUS(true),
    DNS_FAILURE(true),
    CONNECTION_FAILURE(true),
    TLS_FAILURE(true),
    TIMEOUT(true),
    NETWORK_IO_FAILURE(true),
    BLOCKED_DESTINATION(false),
    INVALID_CONFIGURATION(false),
    CANCELLED(false),
    DEFERRED(false);

    private final boolean observation;

    HealthCheckResult(boolean observation) {
        this.observation = observation;
    }

    public boolean isObservation() {
        return observation;
    }
}
