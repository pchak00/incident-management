package com.incidentplatform.application.incident;

import com.incidentplatform.Entity.IncidentEventType;

import java.time.Instant;

public record IncidentEventView(long id, IncidentEventType type, Instant createdAt, String description,
                                Long actorId, String actorName) {}
