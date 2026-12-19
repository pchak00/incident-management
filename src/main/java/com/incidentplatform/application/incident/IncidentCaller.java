package com.incidentplatform.application.incident;

import java.util.OptionalLong;

/** Supplies the engineer ID established by authentication, without reading client-supplied actor data. */
@FunctionalInterface
public interface IncidentCaller {
    OptionalLong currentEngineerId();
}
