package com.incidentplatform.application.incident;

import com.incidentplatform.Entity.HealthStatus;
import com.incidentplatform.Entity.IncidentStatusType;

import java.time.Instant;

public record IncidentView(long id, String description, IncidentStatusType status, Instant createdAt,
                           Instant resolvedAt, long serviceId, String serviceName, HealthStatus serviceHealth,
                           Long acknowledgerId, String acknowledgerName, Long leadId, String leadName,
                           boolean reportAvailable) {}
