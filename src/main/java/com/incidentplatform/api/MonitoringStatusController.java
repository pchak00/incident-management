package com.incidentplatform.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MonitoringStatusController {
    private final boolean enabled;

    MonitoringStatusController(@Value("${incident.monitoring.enabled:false}") boolean enabled) {
        this.enabled = enabled;
    }

    @GetMapping("/api/monitoring/status")
    Status status() {
        return new Status(enabled);
    }

    record Status(boolean enabled) {}
}
