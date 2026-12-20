## Domain Model

### Entities and relationships

| Entity | Responsibility |
|---|---|
| `Service` | Owns monitoring configuration, activation, health status, and consecutive failures. |
| `Engineer` | Holds a durable human identity and independent `RESPONDER` and `ADMIN` roles. |
| `Incident` | Owns acknowledgement, lead assignment, manual resolution, timeline, and the optional report. |
| `IncidentEvent` | Records an immutable timeline entry and its human performer when applicable. |
| `IncidentReport` | Holds editable report content, original author, and creation and update timestamps. |

```mermaid
classDiagram
    class Service {
        -Long id
        -String serviceName
        -String serviceUrl
        -boolean active
        -HealthStatus status
        -int consecutiveFailures
        -int checkIntervalSeconds
        -long monitoringRevision
        
        +rename(String serviceName) void
        +changeUrl(String serviceUrl) void
        +changeCheckInterval(int checkIntervalSeconds) void
        +recordSuccessfulCheck() void
        +recordFailedCheck() void
        +activateService() void
        +deactivateService() void
    }
    
    class Engineer {
        -Long id
        -String engineerName
        -String engineerPosition
        -String email
        -Set ~EngineerRole~ roles
        
        +addRole(EngineerRole role) void
        +removeRole(EngineerRole role) void
        +replaceRoles(Set~EngineerRole~ roles) void
    }
    
    class Incident {
        -Long id
        -Engineer leadEngineerAssigned
        -Engineer acknowledgedBy
        -Instant createdAt
        -Instant resolvedAt
        -Service serviceAffected
        -String incidentDescription
        -List ~IncidentEvent~ activityTimeline
        -IncidentReport report
        -IncidentStatusType status
        
        -addEvent(IncidentEvent event) void
        +getActivityTimeline() List~IncidentEvent~
        +acknowledgeIncident(Engineer engineer) void
        +assignEngineer(Engineer assignedBy, Engineer leadEngineer) void
        +recordServiceRecovery() void
        +recordServiceOutage() void
        +createReport(Engineer author, String content) IncidentReport
        +resolve(Engineer engineer) void
    }
    
    class IncidentReport {
        -Long id
        -Instant createdAt
        -Instant updatedAt
        -String report
        -Incident createdFrom
        -Engineer createdBy
        
        +writeReport(String report) void
    }
    
    class IncidentEvent {
        -Long id
        -IncidentEventType eventType
        -Incident incidentFrom
        -Engineer performedBy
        -Instant createdAt
        -String eventDescription
    }
    
    class IncidentEventType {
        <<enumeration>>
        CREATED,
        ACKNOWLEDGED,
        LEAD_ASSIGNED,
        SERVICE_RECOVERED,
        SERVICE_UNHEALTHY,
        RESOLVED
    }
    
    class IncidentStatusType {
        <<enumeration>>
        OPEN,
        ACKNOWLEDGED,
        WORKING,
        RESOLVED
    }
        
    class EngineerRole {
        <<enumeration>>
        RESPONDER,
        ADMIN
    }
    
    class HealthStatus {
        <<enumeration>>
        UNKNOWN,
        HEALTHY,
        FAILING,
        UNHEALTHY
    }
    
    %% Relationships
    Service "1" --> "0..*" Incident : affected service
    Incident "1" *-- "0..1" IncidentReport : optional postmortem
    Incident "1" *-- "1..*" IncidentEvent : activity timeline
    Incident "0..*" --> "0..1" Engineer : acknowledged by
    Incident "0..*" --> "0..1" Engineer : assigned lead
    IncidentEvent "0..*" --> "0..1" Engineer : performed by
    IncidentReport "0..*" --> "1" Engineer : authored by
    EngineerRole -- Engineer
    IncidentStatusType -- Incident
    HealthStatus -- Service
    IncidentEventType -- IncidentEvent
```

### Service health

Services start active, with a default check interval of 30 seconds, `UNKNOWN` health, and zero failures. The first consecutive failure gives `UNKNOWN`, the second gives `FAILING`, and the third and subsequent failures give `UNHEALTHY`. A success gives `HEALTHY` and clears the failure count. Activation, interval changes, and renames preserve health evidence. An actual URL change resets unconfirmed health to `UNKNOWN` with zero failures. A confirmed `UNHEALTHY` outage persists until a valid success. The failure counter saturates at the integer limit. Actual URL, interval, and activation changes advance the monitoring revision. Renames, observations, and idempotent changes preserve it.

### Engineer identity

Registration trims and lowercases email using `Locale.ROOT`. PostgreSQL rejects duplicate identities without merging records. Engineers start with no roles, and management can atomically replace the complete role set, including clearing it.

### Incident timeline

New incidents start `OPEN` with a system-generated `CREATED` event. Acknowledgement moves the incident to `ACKNOWLEDGED`. Lead assignment moves it to `WORKING`, stores the assignee as lead, and records the assigning engineer as the `LEAD_ASSIGNED` event's performer. Manual resolution records the resolving engineer and moves the incident to `RESOLVED`, even if the service is unhealthy. Callers receive a read-only timeline, which is ordered by timestamp and ID when loaded from PostgreSQL.

An unresolved incident can record `CREATED → SERVICE_RECOVERED → SERVICE_UNHEALTHY → SERVICE_RECOVERED` and continue alternating as genuine transitions occur. Duplicate observations leave the timeline as it was. The aggregate checks the last recorded recovery or outage. The monitoring result processor detects the actual status transition and verifies the snapshot revision before applying it. After manual resolution during a continuous outage, a replacement incident requires a later qualifying transition into `UNHEALTHY`.

`Incident.createReport(author, content)` creates and attaches the optional report. `IncidentReport.writeReport(content)` updates content and `updatedAt` while preserving the originating incident and author. Reports are optional, plain text, and limited to 20,000 Unicode code points. They may be created in any lifecycle state by a RESPONDER or ADMIN. Only the original author with a current response role may edit, including after resolution. Neither operation appends a timeline event.

An authentication account is separate from Engineer. Each provisioned Engineer has at most one account with a BCrypt password hash and credential revision. That revision changes on password replacement. The singleton authentication-state row serializes bootstrap, account provisioning, and changes to the set of usable administrators.

### Human incident permissions

ADMIN includes RESPONDER capabilities without a second role. Both roles can acknowledge. Only ADMIN can assign a lead, and the assignee must be a RESPONDER or ADMIN. The assigned lead may resolve with a current response role, and any ADMIN may resolve. The application obtains actor IDs from the authenticated principal through `IncidentCaller`, loads persisted roles, and records the real actor. ADMIN is also required for management writes. Operational reads require RESPONDER or ADMIN.

### Persistence

Spring Data JPA repositories are implemented for `Service`, `Engineer`, and `Incident`. They provide active-service lookup, engineer lookup by email, incident history by service, and pessimistic write queries for services and incidents. Service configuration and role changes run in application-owned transactions under pessimistic row locks. Flyway manages the schema and Hibernate validates mappings. Monitoring uses Service-first locking and a PostgreSQL partial unique index to enforce one unresolved incident per service. Network I/O operates on immutable snapshots outside the transaction. Human mutations lock the Incident before acquiring Engineer locks in ascending ID order. Report writes also lock the owning Incident and use its existing PostgreSQL large-object mapping. See the [developer reference](docs/development.md#incident-and-report-endpoints) for authorization and transaction rules.
