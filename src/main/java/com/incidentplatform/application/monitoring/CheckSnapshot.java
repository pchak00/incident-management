package com.incidentplatform.application.monitoring;

public record CheckSnapshot(long serviceId, String url, long revision, int intervalSeconds) {
    // The configured endpoint may contain sensitive data even when it cannot be monitored.
    @Override
    public String toString() {
        return "CheckSnapshot[serviceId=" + serviceId + ", revision=" + revision + ", intervalSeconds="
                + intervalSeconds + "]";
    }
}
