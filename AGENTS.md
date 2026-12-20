# AGENTS.md — Incident Management Platform

> **Purpose:** This file is the persistent engineering and domain reference for AI coding agents working on the Incident Management Platform.
>
> An agent must be able to understand the project's purpose, architecture, entities, enumerations, business rules, workflows, invariants, edge cases, and implementation conventions by reading this file alone.
>
> **Read this file completely before analyzing, designing, modifying, or generating project code.**

---

# 1. Agent Operating Instructions

## 1.1 Source of Truth

This document describes the intended MVP behavior and established engineering decisions.

When working on the repository:

1. Read this file.
2. Inspect the relevant existing source code and tests.
3. Identify how the current implementation compares with this specification.
4. Distinguish implemented behavior from intended behavior.
5. Identify contradictions, missing functionality, or unclear requirements.
6. Confirm the requested work falls inside an explicitly approved milestone. Propose the milestone's scope and decisions for approval when needed.

**Never assume a requirement is implemented simply because it is documented here.**

### Decision precedence

If instructions conflict, follow this order:

1. The developer's latest explicit instruction.
2. The current approved project specification.
3. This document.
4. Existing implementation, as evidence of current behavior.
5. Earlier design discussions or agent assumptions.

The existing implementation is not automatically the correct design. Similarly, this document is not evidence that code implementing a requirement already exists.

When a conflict is discovered, explain it rather than silently deciding which behavior to implement.

## 1.2 Required Agent Behavior

The developer approves milestones, establishes domain rules, and makes substantial architectural decisions. The agent implements and verifies approved work and flags conflicts between specifications and implementation.

Within an explicitly approved milestone, the agent may create, modify, and refactor relevant files, implement agreed architectural decisions, write and update tests for approved behavior, execute verification, fix failures, and update documentation. Milestone approval replaces individual file approval. Stay within the agreed scope and preserve established domain rules.

Obtain separate approval for destructive operations, credential changes, remote pushes, history rewriting, substantial architectural changes, and modifications to established business rules. Refer to §21 for local commit authorization and verification.

Keep changes focused and prioritize correctness problems during review. Read and follow [DESIGN.md](DESIGN.md) for all frontend changes. It governs the void. visual identity and presentation, while this file governs engineering and domain behavior.

## 1.3 Maintaining Project Knowledge

Treat this file as living documentation.

Update it when the developer explicitly approves durable changes to:

- Business rules
- Domain relationships
- Entity responsibilities
- Enum definitions
- Lifecycle transitions
- Architecture
- Engineering conventions
- MVP scope

Do not turn temporary task instructions into permanent rules.

Never record passwords, credentials, tokens, or sensitive personal information.

When updating this document, explain which sections changed and why.

---

# 2. Project Overview

## 2.1 Project Name

**Automated Incident Detection and Management Platform**

Repository: `pchak00/incident-management`

## 2.2 Mission

Build a backend-focused system that monitors registered external services, detects sustained failures, automatically creates incidents, coordinates human response, detects technical recovery, and preserves incident history.

The application demonstrates practical backend engineering through:

- Domain modeling
- Business-rule enforcement
- State machines
- Health monitoring
- Scheduled background operations
- REST APIs
- Persistence
- Transaction management
- Concurrency correctness
- Automated testing

This is a portfolio-quality learning project, not an attempt to build a complete PagerDuty replacement.

## 2.3 Main Business Scenario

An administrator registers a service for monitoring.

The platform periodically checks its configured health endpoint.

If the service fails three consecutive checks, it becomes `UNHEALTHY`.

The system creates an incident if no unresolved incident already exists for that service.

An engineer acknowledges the incident.

A lead engineer is assigned.

The incident enters `WORKING`.

Monitoring continues independently of human incident management.

When the service becomes healthy, the system records recovery without automatically resolving the incident.

An authorized engineer manually resolves the incident when appropriate.

The incident and its history remain available afterward.

A later qualifying outage creates a new incident.

## 2.4 Design Principles

1. Domain correctness over unnecessary features.
2. Encapsulated business behavior over unrestricted setters.
3. Explicit lifecycle transitions over arbitrary status changes.
4. Separation of service health from incident lifecycle.
5. Human control over incident resolution.
6. Historical integrity and auditability.
7. Transactional and concurrency-safe state changes.
8. Readable, maintainable Java.
9. Minimal infrastructure for the MVP.
10. Learning and understanding are as important as delivery.

---

# 3. Technology and Architecture

## 3.1 Technology Baseline

The implemented platform baseline is:

| Component | Technology |
|---|---|
| Build and runtime target | Java 21 LTS |
| Backend framework | Spring Boot 4.1.4 |
| Web | Spring Web MVC |
| Persistence | Spring Data JPA / Hibernate |
| Database | PostgreSQL 17 |
| Validation | Jakarta Bean Validation |
| Monitoring support | Spring Boot Actuator |
| Build | Maven Wrapper |
| Local infrastructure | Docker Compose |
| Testing | JUnit, Spring Boot Test, Mockito, Testcontainers |
| Schema management | Flyway and Hibernate schema validation |
| Authentication | Spring Security sessions and BCrypt |
| Dashboard | Same-origin HTML, CSS, and browser JavaScript |

Use the actual `pom.xml`, Maven Wrapper configuration, and project configuration to verify current versions before modifying dependencies or build settings.

The release stack uses a digest-pinned Java 21 container recipe, local Docker Compose, and GitHub Actions configuration. The [OpenAPI contract](docs/api/openapi.yaml) is maintained alongside the controllers. See [ROADMAP.md](ROADMAP.md) for release and publication status.

## 3.2 Architecture

Use a modular monolithic Spring Boot architecture.

Conceptual structure:

```text
Presentation Layer
    Controllers
    Request DTOs
    Response DTOs
    HTTP validation

        |
        v

Application Layer
    Use-case coordination
    Transaction boundaries
    Repositories
    Monitoring orchestration
    Authorization coordination

        |
        v

Domain Layer
    Service
    Engineer
    Incident
    IncidentEvent
    IncidentReport
    Domain enums
    Business methods
    Invariants

        |
        v

Persistence / Infrastructure
    Spring Data JPA
    PostgreSQL
    HTTP health checks
    Scheduling
    Docker Compose
```

This is a responsibility model, not a requirement to create every listed package or component immediately.

## 3.3 Responsibility Boundaries

### Domain Layer

Owns business state and rules.

Examples:

- Incrementing consecutive failures
- Changing service health
- Acknowledging incidents
- Assigning incident leads
- Resolving incidents
- Protecting incident/event relationships

### Application Layer

Coordinates use cases involving multiple components.

Examples:

- Retrieve a service.
- Perform or receive a health check.
- Update the service.
- Check for an unresolved incident.
- Create an incident or append a transition event.
- Persist changes transactionally.

### Controller Layer

Handles HTTP concerns.

Examples:

- Receive a request DTO.
- Trigger request validation.
- Identify the application use case.
- Return a response DTO.

Controllers must not own incident lifecycle rules.

### Infrastructure Layer

Handles external technical concerns.

Examples:

- HTTP requests to monitored endpoints
- Scheduling
- Database connectivity
- Docker infrastructure

## 3.4 Important Architectural Restriction

`HealthMonitor` is not a JPA entity or part of the core domain model.

Monitoring orchestration belongs outside domain entities.

Similarly, `Service` must not directly create or persist incidents.

`Incident` owns its lifecycle, but the application layer coordinates it with repositories and monitoring.

Implement each layer within the approved milestone and preserve the responsibilities above.

---

# 4. Domain Model Overview

The five primary domain entities are:

1. `Service`
2. `Engineer`
3. `Incident`
4. `IncidentEvent`
5. `IncidentReport`

The current domain enumeration concepts are:

1. `HealthStatus`
2. `EngineerRole`
3. `IncidentStatusType`
4. `IncidentEventType`

Inspect the repository for exact declarations.

## 4.1 Relationships

```text
Service (1)
    |
    | 0..*
    v
Incident (1)
    |
    +---- (1..*) IncidentEvent
    |
    +---- (0..1) IncidentReport
```

Engineer relationships:

```text
Engineer
    |
    +---- acknowledges 0..* incidents
    |
    +---- leads 0..* incidents
    |
    +---- performs 0..* events
    |
    +---- authors 0..* reports
```

Each incident has exactly one affected service.

Each incident event belongs to exactly one incident.

Each report belongs to exactly one incident.

An incident has at most one report and one assigned lead.

The acknowledger and lead are distinct associations, but may refer to the same engineer.

These are conceptual relationships, not automatic instructions for JPA cascades or database ownership.

---

# 5. Service Domain

## 5.1 Responsibility

`Service` represents a registered external service that the platform monitors.

It does not represent the external application itself.

It owns:

- Registration information
- Health-check endpoint
- Monitoring configuration
- Activation state
- Current health status
- Consecutive failure count

It must not own incident lifecycle operations.

## 5.2 Fields

| Field | Type | Meaning |
|---|---|---|
| `id` | `Long` | Persistent identity |
| `serviceName` | `String` | Human-readable service name |
| `serviceUrl` | `String` | Health-check endpoint |
| `active` | `boolean` | Whether scheduled monitoring is enabled |
| `status` | `HealthStatus` | Current assessed health |
| `consecutiveFailures` | `int` | Consecutive unsuccessful checks |
| `checkIntervalSeconds` | `int` | Configured interval between checks |
| `monitoringRevision` | `long` | Persisted revision of monitoring configuration |

## 5.3 Constants


DEFAULT_CHECK_INTERVAL_SECONDS = 30
FAILURE_THRESHOLD = 3


The MVP failure threshold is fixed at three consecutive unsuccessful checks.

Do not introduce a per-service failure threshold without approval.

## 5.4 Service Methods

The intended method responsibilities are:

### `rename(...)`

Changes the human-readable service name. Names and URLs need not be unique.

Rules:

- Name must be valid and nonblank.
- Preserve service identity.
- Do not affect historical incidents.

### `changeUrl(...)`

Changes the health-check URL.

Rules:

- URL must satisfy the domain's URL contract.
- The new endpoint must be suitable for HTTP health checks.
- The method must not create or resolve incidents.
- An actual URL change advances the monitoring revision. It clears unconfirmed health and failures, while a confirmed outage remains `UNHEALTHY` until a valid successful observation. An unchanged URL preserves the revision and health evidence.

### `changeCheckInterval(...)`

Changes the configured monitoring interval.

Rules:

- Interval must be positive.
- An actual interval change advances the monitoring revision and preserves health and failure counts. Scheduling uses the new interval.

### `recordSuccessfulCheck()`

Records one successful health check.

Required effect:

```text
status = HEALTHY
consecutiveFailures = 0
```

A successful check breaks any previous consecutive-failure sequence.

The method does not resolve incidents.

### `recordFailedCheck()`

Records one failed health check.

Required effect:

```text
consecutiveFailures = min(consecutiveFailures + 1, integer limit)
```

Health status follows the failure-state rules defined below.

The method does not directly create incidents.

### `activateService()`

Enables monitoring eligibility.

Services start active. Activation and deactivation preserve health status and the failure count. An actual transition advances the monitoring revision. Idempotent calls preserve the revision. Reactivation is eligible promptly after commit.

Do not invent a reset policy.

### `deactivateService()`

Disables scheduled monitoring.

Rules:

- Inactive services must not receive routine scheduled checks.
- Preserve the service's historical incidents.
- Deactivation does not automatically resolve an incident.
- Do not infer that deactivation deletes the service or its history.

## 5.5 HealthStatus Enum

UNKNOWN,
HEALTHY,
FAILING,
UNHEALTHY


### `UNKNOWN`

Meaning:

The platform lacks a reliable healthy/unhealthy assessment.

This includes:

- A newly registered service before monitoring.
- The first consecutive unsuccessful check in the initial failure sequence.

### `HEALTHY`

Meaning:

The most recent successful check confirmed service health.

The consecutive failure count is zero.

### `FAILING`

Meaning:

The service has exactly two consecutive failed checks.

It is approaching the threshold but has not yet reached the condition for incident creation.

### `UNHEALTHY`

Meaning:

The service has reached or exceeded the three-consecutive-failure threshold.

It qualifies for automatic incident creation, subject to duplicate-incident prevention.

## 5.6 Failure Progression

For the initial monitoring sequence:

| Check result | Consecutive failures | Health status |
|---|---:|---|
| Newly registered | 0 | `UNKNOWN` |
| First failure | 1 | `UNKNOWN` |
| Second failure | 2 | `FAILING` |
| Third failure | 3 | `UNHEALTHY` |
| Fourth failure | 4 | `UNHEALTHY` |
| Success | 0 | `HEALTHY` |

Important:

**The threshold is based on consecutive unsuccessful checks, not total historical failures.**

Example:

```text
FAIL
FAIL
SUCCESS
FAIL
FAIL
```

No incident is created because the sequence never reaches three consecutive failures.

The first failure after a successful check also changes the status to `UNKNOWN` with one consecutive failure.

## 5.7 Service Invariants

At minimum:

- Service name must be valid.
- Service URL must satisfy the configured URL contract.
- Check interval must be positive.
- Failure count cannot be negative.
- Health status cannot be null.
- A `HEALTHY` service must have zero consecutive failures.
- `FAILING` corresponds to two consecutive failures.
- `UNHEALTHY` requires at least the failure threshold.

Keep invariants consistent with the exact state-mapping policy implemented in the repository.

## 5.8 URL Validation and Safety

The MVP expects a suitable absolute HTTP or HTTPS health-check URL.

Distinguish domain URL validity from infrastructure network safety.

Before exposing monitoring registration to untrusted clients, mitigate server-side request forgery (SSRF).

Consider:

- Private and loopback addresses
- Cloud metadata endpoints
- Redirect targets
- DNS resolution
- Connection and read timeouts
- Unexpected response sizes

Local development may intentionally monitor localhost endpoints. Do not impose deployment restrictions without an approved environment policy.

---

# 6. Engineer Domain

## 6.1 Responsibility

`Engineer` represents a persistent human identity participating in incident management.

The entity stores engineer information and roles. New engineers start with no roles. Email is trimmed and normalized with `Locale.ROOT` lowercase on registration. PostgreSQL enforces case-insensitive identity uniqueness. Engineers have no management operations for changing identity or deleting records.

It is not itself an authentication mechanism.

## 6.2 Fields

| Field | Type | Meaning |
|---|---|---|
| `id` | `Long` | Persistent identity |
| `engineerName` | `String` | Human-readable name |
| `engineerPosition` | `String` | Job position |
| `email` | `String` | Contact/identity information |
| `roles` | `Set<EngineerRole>` | Assigned roles |

## 6.3 EngineerRole Enum


RESPONDER
ADMIN

Roles are independent.

An engineer may have either role or both, subject to the applicable role-management policy.

### `RESPONDER`

Can acknowledge incidents, receive lead assignments, resolve an incident they currently lead, create reports, and edit reports they authored. Current response permissions are required for mutations. Operational reads, including report reads, require RESPONDER or ADMIN.

### `ADMIN`

Includes responder permissions independently of the RESPONDER role. Administrators can assign eligible leads, including themselves, and resolve any otherwise resolvable incident. Editing a report still requires being its original author. Service and engineer management writes, account provisioning, and resets require ADMIN.

Engineers with no roles cannot perform incident response actions. Stored roles are consulted only after a trusted identity has been established.

## 6.4 Engineer Methods

### `addRole(EngineerRole role)`

Adds the specified role.

Validate non-null role input.

A set should not contain duplicates.

### `removeRole(EngineerRole role)`

Removes the specified role.

Validate the operation against any established entity invariants.

Do not invent restrictions on removing the last role without an approved policy.

### `replaceRoles(Set<EngineerRole> roles)`

Replace the entire role set atomically, including allowing an empty set. Validate the replacement before mutating the entity. Role replacement acquires the authentication-state row first, then locks the administrator and target Engineer rows in ascending ID order. Never remove ADMIN from the final engineer with an account.

## 6.5 Historical Identity Rule

An engineer may be referenced by:

- Incident acknowledgement
- Lead assignment
- Incident events
- Reports

These references must remain historically meaningful.

Deleting an engineer must not silently destroy incident history.

Prefer retention and non-destructive lifecycle management.

## 6.6 Authorization Boundary

There are two separate concepts:

**Entity state:**

```text
Engineer has RESPONDER role
```

**Request authorization:**

```text
The authenticated caller is permitted to perform this operation
```

Incident mutations obtain an engineer ID from the Spring Security principal through `IncidentCaller`. Each authenticated request loads current roles and the credential revision. Privileged commands check persisted roles again in their write transaction. Never derive identity or roles from caller-supplied body fields or headers.

---

# 7. Incident Domain

## 7.1 Responsibility

`Incident` is the primary lifecycle aggregate.

It represents a particular detected outage requiring human attention.

It owns:

- Lifecycle status
- Acknowledgement
- Lead assignment
- Resolution state
- Significant activity history
- Optional report association

Its public business methods must preserve valid lifecycle transitions.

## 7.2 Fields

| Field | Type | Meaning |
|---|---|---|
| `id` | `Long` | Persistent identity |
| `leadEngineerAssigned` | `Engineer` | Optional assigned lead |
| `acknowledgedBy` | `Engineer` | Optional original acknowledger |
| `createdAt` | Timestamp | Incident creation time |
| `resolvedAt` | Timestamp | Optional resolution time |
| `serviceAffected` | `Service` | Required monitored service |
| `incidentDescription` | `String` | Description of detected issue |
| `activityTimeline` | `List<IncidentEvent>` | Ordered significant history |
| `report` | `IncidentReport` | Optional postmortem |
| `status` | `IncidentStatusType` | Current lifecycle state |

Incident, event, and report timestamps use `Instant`.

## 7.3 IncidentStatusType Enum

OPEN
ACKNOWLEDGED
WORKING
RESOLVED


### `OPEN`

A detected incident exists but has not yet been acknowledged.

Expected:

```text
acknowledgedBy = null
leadEngineerAssigned = null
resolvedAt = null
```

The initial timeline includes `CREATED`.

### `ACKNOWLEDGED`

A responder has acknowledged the incident.

Expected:

```text
acknowledgedBy != null
leadEngineerAssigned = null
resolvedAt = null
```

Acknowledger identity is preserved.

### `WORKING`

A lead engineer has been assigned.

For this MVP:

**WORKING means the incident has an assigned lead.**

There is no independent "start working" action.

Expected:

```text
acknowledgedBy != null
leadEngineerAssigned != null
resolvedAt = null
```

### `RESOLVED`

The human-managed incident lifecycle has been manually completed.

Expected:

```text
acknowledgedBy != null
leadEngineerAssigned != null
resolvedAt != null
```

Historical acknowledgement and assignment information remain stored.

## 7.4 Allowed Lifecycle

```text
OPEN
  |
  | acknowledgeIncident
  v
ACKNOWLEDGED
  |
  | assignEngineer
  v
WORKING
  |
  | resolve
  v
RESOLVED
```

Only these forward transitions are part of the initial MVP.

## 7.5 Forbidden Lifecycle Transitions

Examples:

```text
OPEN -> WORKING
OPEN -> RESOLVED

ACKNOWLEDGED -> RESOLVED

WORKING -> OPEN
WORKING -> ACKNOWLEDGED

RESOLVED -> OPEN
RESOLVED -> WORKING
```

Do not implement reopening.

Do not automatically change lifecycle status based on service health.

Do not implement lead reassignment without approval.

## 7.6 Incident Creation

An incident is created by the monitoring/application workflow after a qualifying outage.

Creation requirements:

- A valid affected service exists.
- Incident description is valid.
- Creation timestamp is recorded.
- Initial status is `OPEN`.
- No acknowledger exists.
- No lead exists.
- No resolution timestamp exists.
- A `CREATED` event is recorded.

Incident creation and its initial event must be persisted consistently.

The ordinary MVP API should not allow arbitrary callers to bypass monitoring rules and create duplicate incidents.

## 7.7 `acknowledgeIncident(Engineer)`

Purpose:

Record the engineer who acknowledged the incident.

Preconditions:

- Incident exists.
- Incident status is `OPEN`.
- Engineer is valid.
- No previous acknowledgement has completed.

Effects:

```text
acknowledgedBy = engineer
status = ACKNOWLEDGED
```

Append:

```text
ACKNOWLEDGED
```

The same engineer must not be replaced through a second acknowledgement.

Repeated acknowledgement is not an opportunity to overwrite ownership.

## 7.8 `assignEngineer(Engineer assignedBy, Engineer leadEngineer)`

Purpose:

Assign exactly one lead engineer.

Preconditions:

- Incident status is `ACKNOWLEDGED`.
- The incident already has an acknowledger.
- Initiating and assigned engineers are required. Request authorization belongs to the application/security boundary.
- No lead has previously been assigned.

Effects:

```text
leadEngineerAssigned = leadEngineer
status = WORKING
```

Append:

```text
LEAD_ASSIGNED
```

The event records `assignedBy` as `performedBy` and describes who received the assignment.

There is no separate transition for beginning work.

### Self-assignment

Allowed.

Example:

```text
Alice acknowledges.
Alice becomes lead.
```

### Different engineer assignment

Also allowed.

Example:

```text
Alice acknowledges.
Bob becomes lead.
```

### Reassignment

Not part of the initial MVP.

Do not add reassignment APIs, history, or behavior without approval.

## 7.9 `resolve(...)`

Purpose:

Manually complete an incident's lifecycle.

Required conditions:

- Current status is `WORKING`.
- A lead engineer has been assigned.
- The incident has previously been acknowledged.
- The actor is an ADMIN or the assigned lead with a current response role.

Effects:

```text
status = RESOLVED
resolvedAt = current time
```

Append:

```text
RESOLVED
```

The event must preserve the identity of the engineer who performed the resolution.

`resolve(Engineer)` records the supplied resolving engineer. The application must obtain the engineer through the trusted caller boundary, which is connected to the authenticated principal.

### Critical business rule

**Resolution does not require the affected service to be HEALTHY.**

The system distinguishes technical monitoring state from human incident-management decisions.

An incident may be manually resolved even when the service is currently unhealthy, provided the approved lifecycle and authorization requirements are satisfied.

Do not silently add a `service.status == HEALTHY` precondition.

## 7.10 `recordServiceRecovery(...)`

Purpose:

Record a genuine monitored transition into healthy service state.

Rules:

- It is a system-observed event.
- It does not change incident lifecycle status.
- It does not assign engineers.
- It does not resolve the incident.
- Repeated identical monitoring results must not create duplicate recovery events.

Expected event:

```text
SERVICE_RECOVERED
```

## 7.11 `recordServiceOutage(...)`

Purpose:

Record a genuine renewed outage while an incident is still unresolved.

Expected event:

```text
SERVICE_UNHEALTHY
```

This is distinct from creating a brand-new incident.

A renewed outage under an already unresolved incident remains associated with the existing incident.

Do not append outage events for every unsuccessful health check.

## 7.12 Timeline insertion

`addEvent(...)` is private. `getActivityTimeline()` provides a read-only view. Persisted events are ordered by creation timestamp and ID.

Do not expose unrestricted event insertion that permits:

- Fake lifecycle events
- Events belonging to another incident
- Duplicate creation events
- Invalid chronological history
- Events after final resolution
- Unauthorized mutation of historical facts

Lifecycle methods should produce their corresponding events as part of their operations.

Investigation-related events are conceptually possible, but adding event categories requires explicit design approval.

## 7.13 `createReport(Engineer author, String content)`

Creates and attaches the incident's optional report. The aggregate rejects a second report and validates the author and content before attaching one. The report retains its original incident and author. Creation is permitted in any lifecycle state with current response permission. Editing is restricted to the original author with current response permission.

## 7.14 Incident Invariants

Important consistency requirements include:

- Affected service is required.
- Description is valid.
- Status is required.
- Creation timestamp is required.
- Unresolved incidents have no resolution timestamp.
- Resolved incidents have a resolution timestamp.
- `OPEN` has no acknowledger or lead.
- `ACKNOWLEDGED` has an acknowledger but no lead.
- `WORKING` has an acknowledger and lead.
- `RESOLVED` preserves its acknowledger and lead.
- Resolution timestamp cannot precede creation.
- Related events and reports belong to this incident.

Do not enforce exact audit-event counts by repeatedly scanning entire event history during every mutation.

Use dedicated tests for event sequencing and multiplicity.

---

# 8. IncidentEvent Domain

## 8.1 Responsibility

`IncidentEvent` represents a completed significant historical event.

It is not a task, notification queue item, or pending operation.

Events explain what happened and when.

## 8.2 Fields

| Field | Type | Meaning |
|---|---|---|
| `id` | `Long` | Persistent identity |
| `eventType` | `IncidentEventType` | Type of historical event |
| `incidentFrom` | `Incident` | Owning incident |
| `performedBy` | `Engineer` | Optional human actor |
| `createdAt` | Timestamp | When event occurred |
| `eventDescription` | `String` | Human-readable event details |

Verify exact existing field names before changes.

## 8.3 IncidentEventType Enum

The intended current event vocabulary is:


CREATED
ACKNOWLEDGED
LEAD_ASSIGNED
SERVICE_RECOVERED
SERVICE_UNHEALTHY
RESOLVED


### `CREATED`

Meaning:

The platform created the incident after a qualifying outage.

Actor:

System.

Expected once during incident creation.

### `ACKNOWLEDGED`

Meaning:

An engineer acknowledged the incident.

Actor:

Human engineer.

Expected during:

```text
OPEN -> ACKNOWLEDGED
```

### `LEAD_ASSIGNED`

Meaning:

An engineer was assigned as incident lead.

Actor:

Human engineer initiating the assignment.

Expected during:

```text
ACKNOWLEDGED -> WORKING
```

### `SERVICE_RECOVERED`

Meaning:

Monitoring observed a genuine transition from an unhealthy outage state into healthy operation.

Actor:

System.

Does not change the incident lifecycle status.

### `SERVICE_UNHEALTHY`

Meaning:

Monitoring observed a qualifying renewed outage while the same incident remained unresolved.

Actor:

System.

Do not confuse this with every failed check or the incident's initial `CREATED` event.

### `RESOLVED`

Meaning:

An authorized engineer manually resolved the incident.

Actor:

Human engineer.

Expected during:

```text
WORKING -> RESOLVED
```

## 8.4 Event Immutability

Historical events must not be arbitrarily edited or deleted.

Once recorded, an event describes a fact.

Do not provide generic public setters that allow callers to rewrite:

- Event type
- Incident ownership
- Historical actor
- Event timestamp

JPA persistence does not justify unrestricted mutation methods.

## 8.5 Human vs System Events

| Event | Origin | Human performer |
|---|---|---|
| `CREATED` | Monitoring system | No |
| `ACKNOWLEDGED` | Engineer | Yes |
| `LEAD_ASSIGNED` | Engineer | Yes |
| `SERVICE_RECOVERED` | Monitoring system | No |
| `SERVICE_UNHEALTHY` | Monitoring system | No |
| `RESOLVED` | Engineer | Yes |

For human events, preserve the actual actor, not merely the incident's current lead.

## 8.6 Timeline Ordering

The timeline must preserve a meaningful chronological sequence.

For example:

```text
10:01 CREATED
10:03 ACKNOWLEDGED
10:04 LEAD_ASSIGNED
10:09 SERVICE_RECOVERED
10:15 RESOLVED
```

A recovery event can occur before acknowledgement or lead assignment.

Do not assume all monitoring events happen after `WORKING`.

## 8.7 Events to Avoid

Do not record routine events such as:

- Every successful health check
- Every failed health check
- Every page view
- Every database read
- Every controller invocation

Record significant business facts only.

---

# 9. IncidentReport Domain

## 9.1 Responsibility

`IncidentReport` represents an optional postmortem or written incident explanation.

Reports are not mandatory for resolution.

## 9.2 Fields

Current intended model:

| Field | Type | Meaning |
|---|---|---|
| `id` | `Long` | Persistent identity |
| `report` | `String` | Report content |
| `createdFrom` | `Incident` | Owning incident |
| `createdBy` | `Engineer` | Original author |
| `createdAt` | Timestamp | Initial creation time |
| `updatedAt` | Timestamp | Last update time |

Inspect the existing implementation for exact names and implemented fields.

## 9.3 `writeReport(...)`

Purpose:

Update existing report content. Create a new report through `Incident.createReport(Engineer, String)`.

Rules:

- Report content must be nonblank plain text and at most 20,000 Unicode code points.
- Preserve the original incident relationship.
- Preserve the original author.
- Refresh `updatedAt` after approved edits.
- Do not create duplicate reports for the same incident.

## 9.4 Report Rules

- A report is optional.
- A report belongs to exactly one incident.
- An incident can have at most one report.
- A report cannot be reassigned to another incident.
- Reports remain part of incident history.
- Report existence is not required for resolution.

## 9.5 Report Permissions and Lifecycle

A RESPONDER or ADMIN can create a report at any point, including after manual resolution. The original author may edit it before or after resolution if they retain either response role. A different administrator cannot edit it. Report writes preserve incident ownership, author identity, and creation time and append no incident events. Deletion, multiple authors, and version history are outside the MVP.

---

# 10. Automated Monitoring Workflow

This section defines the interaction between monitoring infrastructure, `Service`, and `Incident`.

## 10.1 Scheduled Monitoring

`monitoring` contains scheduling, HTTP checks, destination policy, and bounded execution. `application.monitoring` contains immutable snapshots, structured results, and the transactional processor. Monitoring is disabled by default and supports one monitoring instance. Polling defaults to one second. The scheduler submits the oldest due active services to eight workers by default with no queue, defers saturated work, and maintains one in-flight check per service. It measures the service interval from check completion and keeps scheduling metadata in memory.

For each active service due for checking:

1. Obtain service configuration.
2. Recheck the snapshot against active configuration and perform the outbound check outside any database transaction.
3. Classify the response or transport result. Policy blocks, invalid configuration, cancellation, capacity exhaustion, and unexpected errors are not health evidence.
4. In a new transaction lock the Service row. Discard results for a missing or inactive service or a changed URL or revision. Apply valid observations through domain methods.
5. Detect meaningful health transitions.
6. Determine whether an unresolved incident exists.
7. Create an incident or append an event when required.
8. Persist changes consistently.

Monitoring continues while incidents remain unresolved.

## 10.2 Successful Check

On success:

```text
Service.recordSuccessfulCheck()
```

Effects:

```text
consecutiveFailures = 0
status = HEALTHY
```

If this is a genuine recovery from an unhealthy outage and an unresolved incident exists, append `SERVICE_RECOVERED`.

A routine repeated success does not append another recovery event.

## 10.3 Failed Check

On failure:

```text
Service.recordFailedCheck()
```

Effects:

```text
consecutiveFailures = min(consecutiveFailures + 1, integer limit)
```

When the count reaches three:

```text
status = UNHEALTHY
```

A qualifying outage is detected.

## 10.4 Incident Creation Rule

When a monitored service enters `UNHEALTHY`:

```text
IF unresolved incident exists:
    use the existing incident
ELSE:
    create a new OPEN incident
```

The creation workflow records `CREATED`.

Application orchestration must compare the service status before and after applying a check. Only a genuine transition into `UNHEALTHY` qualifies for creation or a renewed outage event. Continued failure after manual resolution creates no replacement incident.

## 10.5 Exactly One Unresolved Incident

For each service:

```text
Maximum unresolved incidents = 1
```

Unresolved means:

```text
OPEN
ACKNOWLEDGED
WORKING
```

Resolved means:

```text
RESOLVED
```

The result processor locks Service first, then the unresolved Incident if needed. Flyway V4 enforces uniqueness independently with a PostgreSQL partial unique index over the unresolved statuses.

## 10.6 Monitoring Is Independent of Incident Ownership

A service can recover:

- Before acknowledgement
- After acknowledgement
- After lead assignment

Regardless, monitoring may record its recovery on the unresolved incident.

The recovery must not automatically alter:

```text
OPEN
ACKNOWLEDGED
WORKING
```

---

# 11. Complete End-to-End Workflows

## Workflow A — Register a Service

1. An authorized administrator submits valid registration data.
2. Request DTO validation runs.
3. Application logic creates the Service entity.
4. Domain contracts validate the service configuration.
5. Service is persisted.
6. The scheduler eventually checks the service if active and due.

Initial health:

```text
UNKNOWN
```

Services start active with zero consecutive failures.

## Workflow B — Detect Initial Outage

Given:

```text
Service = Payment API
Health = UNKNOWN
Failures = 0
```

Check sequence:

```text
FAIL #1 -> UNKNOWN, failures = 1
FAIL #2 -> FAILING, failures = 2
FAIL #3 -> UNHEALTHY, failures = 3
```

Application workflow:

```text
Unresolved incident exists?
    NO
        |
        v
Create Incident
        |
        v
Status = OPEN
        |
        v
Append CREATED
```

## Workflow C — Continued Outage

Given:

```text
Service = UNHEALTHY
Incident = OPEN
```

Additional checks:

```text
FAIL
FAIL
FAIL
```

Expected:

- Service remains unhealthy.
- Consecutive failure count may increase.
- Existing incident remains open.
- No duplicate incident is created.
- No duplicate outage-transition event is appended.

## Workflow D — Acknowledge Incident

Given:

```text
Incident = OPEN
```

Alice acknowledges.

Expected:

```text
status = ACKNOWLEDGED
acknowledgedBy = Alice
```

Timeline:

```text
CREATED
ACKNOWLEDGED
```

A second engineer cannot replace Alice by acknowledging the same incident again.

## Workflow E — Assign Lead

Given:

```text
Incident = ACKNOWLEDGED
```

Alice, an authorized administrator, assigns Bob.

Expected:

```text
status = WORKING
leadEngineerAssigned = Bob
```

Timeline:

```text
CREATED
ACKNOWLEDGED
LEAD_ASSIGNED
```

The assignment event records Alice as the performer.

Alice may alternatively assign herself.

## Workflow F — Recover Before Acknowledgement

Given:

```text
Service = UNHEALTHY
Incident = OPEN
```

Next check succeeds.

Expected:

```text
Service = HEALTHY
Failures = 0

Incident = OPEN
```

Timeline:

```text
CREATED
SERVICE_RECOVERED
```

The incident still requires acknowledgement and lead assignment before manual resolution.

## Workflow G — Recover During Work

Given:

```text
Service = UNHEALTHY
Incident = WORKING
```

Successful check:

```text
Service = HEALTHY
Incident = WORKING
```

Append:

```text
SERVICE_RECOVERED
```

The lead can continue investigating.

## Workflow H — Manual Resolution

Given:

```text
Incident = WORKING
Lead = Bob
```

An authorized engineer requests resolution.

Expected:

```text
status = RESOLVED
resolvedAt = now
```

Append:

```text
RESOLVED
```

The resolution event records the actual engineer who performed the action.

The service's health does not automatically determine whether resolution is allowed.

## Workflow I — New Outage After Resolution

Given:

```text
Incident #1 = RESOLVED
```

The same service later experiences a new qualifying outage.

Expected:

```text
Create Incident #2
```

Do not reopen Incident #1.

Preserve both incidents.

## Workflow J — Recovery Followed by Another Outage

Given:

```text
Incident #1 = WORKING
Service = UNHEALTHY
```

Monitoring succeeds:

```text
Service -> HEALTHY
Append SERVICE_RECOVERED
```

Later, monitoring detects three consecutive failures:

```text
Service -> UNHEALTHY
```

Because Incident #1 remains unresolved:

```text
Do not create Incident #2
Append SERVICE_UNHEALTHY
```

Later recovery:

```text
Service -> HEALTHY
Append SERVICE_RECOVERED
```

Example timeline:

```text
CREATED
ACKNOWLEDGED
LEAD_ASSIGNED
SERVICE_RECOVERED
SERVICE_UNHEALTHY
SERVICE_RECOVERED
RESOLVED
```

Important:

Multiple genuine cycles are allowed.

Repeated observations without genuine transitions must not create duplicates.

The aggregate implements this sequence by finding the latest recovery or outage event. A recovery is allowed after the initial outage or a recorded renewed outage, and a renewed outage requires a recorded recovery. The application layer must identify genuine monitoring transitions before invoking these methods.

## Workflow K — Deactivate a Service

An administrator deactivates a service.

Expected:

- Future scheduled health checks stop.
- Service registration remains.
- Historical incidents remain.
- Existing incidents are not automatically resolved.
- Existing reports and events remain intact.

Workers recheck active configuration before starting HTTP. An already dispatched request can finish, but deactivation invalidates its snapshot. Reactivation does not make that result valid again.

## Workflow L — Optional Incident Report

An authorized engineer prepares a report.

Expected:

- The report is associated with one incident.
- Original author identity is preserved.
- No second report is attached to the same incident.
- Only its original author with current response permissions may update it, including after resolution.
- Report existence is not a prerequisite for resolution.

---

# 12. Edge Cases and Required Behavior

This section is especially important for coding agents.

## 12.1 Failed Checks Are Not Consecutive

Sequence:

```text
FAIL
FAIL
SUCCESS
FAIL
FAIL
```

Expected:

No qualifying three-failure outage.

## 12.2 Continuous Failure After Incident Creation

Sequence:

```text
FAIL
FAIL
FAIL
FAIL
FAIL
```

Expected:

One unresolved incident, not three incidents.

## 12.3 Two Engineers Acknowledge Simultaneously

Alice and Bob attempt acknowledgement at the same time.

Expected:

Only one acknowledgement succeeds.

The stored acknowledger must not be overwritten.

Use an appropriate concurrency strategy at the application/persistence layer.

## 12.4 Concurrent Health Checks Cross Threshold

Two monitoring processes observe the same service.

Expected:

- Failure counters remain consistent.
- No duplicate unresolved incident is created.
- Health transition events are not duplicated.

Do not rely exclusively on an unprotected repository existence check.

## 12.5 Assign Before Acknowledgement

Attempt:

```text
OPEN -> assignEngineer(Alice, Bob)
```

Expected:

Reject without mutation.

## 12.6 Assign a Second Lead

Given:

```text
WORKING
Lead = Bob
```

Attempt to assign Alice.

Expected:

Reject under current MVP rules.

No reassignment feature exists yet.

## 12.7 Resolve Without Lead

Attempt to resolve from `OPEN` or `ACKNOWLEDGED`.

Expected:

Reject without mutation.

## 12.8 Resolve Already Resolved Incident

Given:

```text
RESOLVED
```

Another resolution attempt occurs.

Expected:

No second resolution event or rewritten resolution timestamp.

Treat according to the approved domain command contract rather than silently performing another transition.

## 12.9 Recovery Before Acknowledgement

A service becomes healthy while the incident remains `OPEN`.

Expected:

Record genuine recovery.

Do not acknowledge or resolve automatically.

## 12.10 Repeated Healthy Checks

Sequence after an outage:

```text
SUCCESS
SUCCESS
SUCCESS
```

Expected:

One genuine recovery event, not three.

## 12.11 Renewed Outage During an Unresolved Incident

Sequence:

```text
UNHEALTHY
HEALTHY
UNHEALTHY
```

Expected:

The existing unresolved incident records the genuine renewed outage.

No new incident is opened.

## 12.12 Repeated Failed Checks While Unhealthy

Expected:

No repeated `SERVICE_UNHEALTHY` event for the same continuous outage.

## 12.13 Monitoring After Resolution

Once an incident is resolved, monitoring results must not append new outage/recovery events to that historical incident.

A genuinely new qualifying outage creates a new incident.

Continued checks while the service stays `UNHEALTHY` create no replacement. A new incident requires a subsequent qualifying transition into `UNHEALTHY`.

## 12.14 Invalid Monitoring URL

Expected:

The domain rejects URLs that violate its HTTP/HTTPS syntax contract. The worker additionally rejects unsupported or unallowlisted destinations before HTTP and leaves recorded health unchanged.

## 12.15 Network Timeout

A deadline expiry for a permitted check counts as one failed observation. Local deferral, cancellation, and configuration rejection do not affect health. Only health transitions can trigger incident workflow changes.

## 12.16 Service Deactivated During Incident

Expected:

- Monitoring stops.
- Incident remains in its current lifecycle state.
- Human incident operations remain governed by the incident rules.

## 12.17 Report Ownership

Create reports through their owning incident. An existing report cannot be transferred.

## 12.18 Duplicate Report Attachment

Expected:

Prevent a second report from being attached when one already exists.

## 12.19 Historical Engineer Removed

Expected:

Past acknowledgements, assignments, events, and reports retain valid historical references.

Do not cascade-delete history.

## 12.20 Invalid Domain Operation

If a domain operation is rejected:

- Validate before mutation.
- Preserve prior valid entity state.
- Do not append an event for an unsuccessful operation.
- Avoid partial updates to related entities.
- Preserve transactional consistency.

---

# 13. Design by Contract

## 13.1 Domain Contract Library

Use Guava:

Preconditions.checkArgument(...)
Preconditions.checkState(...)
Preconditions.checkNotNull(...)

Do not introduce custom domain exception classes unless the developer explicitly approves a change to this policy.

## 13.2 `checkArgument`

Use for invalid method and constructor arguments.

Examples:

- Null required argument
- Blank name
- Invalid interval
- Invalid supplied value

## 13.3 `checkState`

Use for invalid current object state, violated invariants, and disallowed state-dependent operations.

Examples:

- Attempting assignment before acknowledgement
- Resolving without valid lifecycle state
- Modifying an already resolved incident

These examples describe contract categories; preserve existing exception semantics where implemented.

## 13.4 `checkInvariant()`

Every domain entity should have a private:

checkInvariant()

Invoke it:

- After public construction
- After state-changing operations
- Before mutation when verifying existing state is a meaningful precondition

Use it to verify essential object consistency.

Do not create unnecessary full-history scans or duplicate every existing precondition.

## 13.5 Mutation Safety

Validate before mutating.

For multi-step operations, ensure rejected operations do not leave partial changes.

Example:

```text
Validate lifecycle
Validate engineer
Validate ownership
Apply mutation
Append event
Verify invariant
```

The actual implementation may require a transaction or a carefully designed aggregate method to preserve consistency.

## 13.6 Domain Error Handling

Current policy:

- Guava contract checks within the domain.
- No new custom domain exception classes without approval.
- No Spring HTTP exceptions inside entities.
- Use Spring ProblemDetail at the API boundary. Agree on error types and status mapping for each approved API.

---

# 14. DTO and API Validation

## 14.1 Request DTOs

Use Jakarta Bean Validation:

@NotBlank
@NotNull
@Email
@Positive
@Size
@Valid


as appropriate.

## 14.2 Controllers

Controllers should:

1. Receive request DTOs.
2. Trigger validation with `@Valid`.
3. Delegate to application services.
4. Return response DTOs.

Controllers must not directly mutate entity lifecycle fields.

## 14.3 Domain Validation Still Applies

DTO validation does not replace domain contracts.

The domain must remain valid when called from:

- REST controllers
- Scheduled monitoring jobs
- Application services
- Unit tests
- Future messaging integrations

## 14.4 Avoid Exposing Entities

Do not return raw JPA entities from public API endpoints.

Use response DTOs to prevent:

- Persistence leakage
- Circular serialization
- Lazy-loading surprises
- Uncontrolled exposure of internal fields

## 14.5 API Resources

Phase 2 implements the service and engineer management routes in [development guide](docs/development.md#management-endpoints). All profiles require authentication for operational APIs. The `local-management` profile allows local HTTP cookies and enforces loopback binding. Pagination is zero-based, with size 20 by default, a limit of 100, and ID sorting. Service PATCH preserves omitted properties and rejects explicit nulls. Errors use ProblemDetail.

Phase 4 adds incident details, filters, paginated timelines, lifecycle commands, and report retrieval and writes. Incident pages sort by creation time and ID descending. Timelines sort by creation time and ID ascending. Detail DTOs contain current service health and minimal engineer summaries. The authentication endpoints and account provisioning contracts are recorded in [development guide](docs/development.md#authentication-endpoints). Writes reject missing trusted identity with 401 and insufficient authorization with 403. Expected lifecycle and duplicate-report conflicts use 409. See [development guide](docs/development.md#incident-and-report-endpoints) for exact contracts.

---

# 15. JPA and Persistence Rules

## 15.1 JPA Entity Design

Use:

- Private fields
- Field-based persistence access
- Protected no-argument constructor
- Necessary getters
- Explicit domain mutation methods

**Do not add public setters merely for Hibernate.**

Hibernate can hydrate fields directly using field-based access.

## 15.2 Enum Persistence

Persist enums as strings:

@Enumerated(EnumType.STRING)

Do not use ordinal persistence.

Stable string values improve database readability and reduce accidental corruption when enum declarations change order.

## 15.3 Relationship Management

For bidirectional relationships:

- Maintain the owning side correctly.
- Keep parent references and collections consistent.
- Avoid transferring historical child entities to different aggregates.
- Choose cascades explicitly.

Conceptual UML ownership is not automatic permission for cascading deletion.

## 15.4 Database Integrity

Design appropriate:

- Primary keys
- Foreign keys
- Nullability constraints
- Uniqueness rules
- Transaction boundaries
- Concurrency protections

The one-unresolved-incident-per-service rule requires a concurrency-safe implementation.

## 15.5 Transactional Consistency

Related operations should persist atomically.

Examples:

```text
Create Incident
+
Create CREATED event
```

and:

```text
Acknowledge Incident
+
Append ACKNOWLEDGED event
```

must not leave partially persisted histories.

## 15.6 Monitoring Lock Order and Repository Baseline

Application services own transaction boundaries. For incident creation and monitoring updates, acquire the Service write lock first, then look up and lock the unresolved Incident in the same transaction. Apply health changes and any incident or timeline changes atomically. Follow the same lock order whenever an operation needs both rows. Human lifecycle and report operations lock Incident first, then the Engineer actor and any required assignee in ascending ID order. Human incident operations do not acquire Service write locks. Service configuration locks Service then the Engineer actor. Bootstrap, role replacement, and provisioning first write-lock the singleton authentication-state row, then acquire any required Engineer rows in ascending ID order. Password changes and resets serialize on the Engineer row. Never acquire Service or Incident write locks after Engineer locks.

Spring Data JPA repository methods currently available:

- `ServiceRepository.findAllByActiveTrue()`, immutable active check snapshot queries, filtered pagination, and `findByIdForUpdate(Long)`.
- `EngineerRepository.findByEmail(String)`, normalized identity existence checks, `findByIdForUpdate(long)`, and batched role fetch for paged results.
- `IncidentRepository.findByIdForUpdate(Long)`, `findUnresolvedByServiceIdForUpdate(Long)`, and `findAllByServiceAffectedIdOrderByCreatedAtDesc(Long)`.

The `ForUpdate` queries request pessimistic write locks within an active transaction. An empty result from the unresolved-incident query locks no incident row. The PostgreSQL partial unique index covers the service foreign key for `OPEN`, `ACKNOWLEDGED`, and `WORKING`; resolved history is unrestricted.

## 15.7 Persistence Tests

Use PostgreSQL Testcontainers for database behavior. Spring supplies the disposable connection to Flyway and JPA. Follow the test setup in [README.md](README.md).

For relationship correctness:

1. Persist.
2. Flush.
3. Clear the persistence context.
4. Reload.
5. Verify persisted state and associations.

An in-memory JPA object graph alone does not prove mappings work.

## 15.8 Schema Evolution

Flyway owns schema changes and Hibernate validates mappings. V1 establishes the domain schema and V2 adds case-insensitive engineer email uniqueness. Existing databases require a verified, explicit adoption procedure in [development guide](docs/development.md#adopt-flyway-on-an-existing-database). V3 adds the persisted monitoring revision. V4 rejects legacy duplicate unresolved incidents and leaves them intact for operator review. V5 indexes incidents for newest-first pagination. V6 adds authentication accounts, credential revisions, and the singleton guard row. Report content uses the existing PostgreSQL large-object mapping.

---

# 16. Security Boundaries

Spring Security uses server-side sessions, session fixation protection, HttpOnly SameSite cookies, and CSRF for all writes including login and logout. A separate BCrypt account is linked to each provisioned Engineer by ID. The normalized Engineer email is the login identifier. Require passwords of at least 12 Unicode code points and at most 72 UTF-8 bytes. Advancing the account credential revision revokes old sessions. Roleless accounts may authenticate and change their own passwords but cannot use operational APIs.

Management APIs require authentication in all profiles and the default listener is loopback. Registration and configuration requests do not perform outbound I/O or authorize callers based on stored roles or headers. Monitoring is separately opt-in and requires exact operator-approved endpoints. Internal endpoints use a separate trusted list. GET checks have a bounded deadline, reject redirects, avoid proxy credentials and cookies, and classify headers without reading bodies. Trust approved DNS names and enforce deployment egress restrictions because an address check does not bind the connection to that lookup.

Important principles:

- Do not trust client-provided engineer identity.
- Authorization must be checked at the appropriate application/security boundary.
- Do not allow unauthenticated users to configure arbitrary monitoring targets in an exposed deployment.
- Prevent unsafe HTTP destination access.
- Control redirects and request timeouts.
- Do not commit database credentials.
- Use environment variables for sensitive configuration, including `DB_PASSWORD`.

The domain must not contain Spring Security or HTTP-specific code merely to enforce business invariants.

Release Compose publishes HTTP on loopback, permits its local session cookie explicitly, and keeps PostgreSQL and demo endpoints private. Use the separate bootstrap overlay for first-time initialization. Keep verification project names, ports, and volumes separate from owner environments. [Release security](docs/release/security.md)

---

# 17. Testing Requirements

Testing is essential because the project centers on stateful behavior.

## 17.1 Service Unit Tests

Cover:

- Valid construction
- Invalid configuration
- Initial health
- First failure
- Second failure
- Threshold failure
- Continued failure
- Successful recovery
- Failure-counter reset
- Activation/deactivation
- Interval updates
- Invalid method arguments

## 17.2 Incident Lifecycle Tests

Cover:

- Incident creation
- Initial `CREATED` event
- Successful acknowledgement
- Duplicate acknowledgement rejection
- Successful lead assignment
- Self-assignment
- Assignment before acknowledgement rejection
- Reassignment rejection
- Successful manual resolution
- Resolution without lead rejection
- Duplicate resolution rejection
- Resolution while service remains unhealthy
- Preservation of actor identity

## 17.3 Event Tests

Cover:

- Correct event types
- Correct owning incident
- Correct performer association
- Ordered timeline
- Significant events only
- Duplicate recovery suppression
- Genuine repeated recovery/outage cycles
- No events appended after resolution

## 17.4 Report Tests

Cover:

- Optional report
- Valid association
- Report ownership
- Original author preservation
- Content update behavior
- Duplicate report rejection
- Prevention of report transfer

## 17.5 Monitoring Tests

When the monitoring layer is approved and implemented, cover:

- Scheduled eligibility
- Correct health-check result interpretation
- Failure threshold
- Automatic creation
- Duplicate incident prevention
- Continued monitoring during incidents
- Recovery detection
- Renewed outages
- Monitoring after resolution
- Deactivated services

## 17.6 Concurrency Tests

Cover important races such as:

- Simultaneous health checks
- Duplicate incident creation
- Simultaneous acknowledgement
- Concurrent resolution requests
- Concurrent event insertion

Do not introduce heavy distributed infrastructure solely to address these tests.

## 17.7 Testing Honesty

Never claim tests passed without executing them.

Report:

- Commands executed
- Tests that passed
- Tests that failed
- Tests not run
- Environmental limitations

---

# 18. Explicitly Out-of-Scope Features

Do not implement without approval:

- Kafka or other message brokers
- Redis
- Microservices
- Kubernetes
- Advanced on-call scheduling
- Escalation policies
- SMS/email delivery
- Multiple incident leads
- Lead reassignment
- Incident task management
- Automatic incident resolution
- Automatic remediation
- AI incident diagnosis
- Mandatory incident reports
- Complex reporting workflows
- Advanced analytics
- Large frontend application
- Production-grade identity platform as an initial prerequisite

These may be useful future features, but they are not part of the focused MVP.

---

# 19. Open Design Decisions

The following must not be silently treated as finalized.

## 19.1 Monitoring Operations

The Phase 3 single-instance scheduler and stale-result rules are implemented. Configure operator-trusted endpoints and deployment egress before enabling monitoring. Arbitrary destination support and distributed scheduling remain outside v1.0.

## 19.3 Authentication Rollout

Bootstrap is explicit, uses an owner-only secret file, and closes permanently after the first successful setup. An existing Engineer can be linked only with a matching ID and email and an existing ADMIN role. Administrators can provision accounts and reset passwords. Engineers can change their own passwords with current-password confirmation. Keep runtime exposure local until HTTPS deployment configuration and login-abuse protection are approved.

## 19.5 Persistence Rollout

Use the verified Flyway adoption and duplicate-remediation procedure for existing databases. Any repair of existing incident history requires operator review.

---

# 20. Implementation Roadmap

See [ROADMAP.md](ROADMAP.md) for approved milestones, deliverables, and exit criteria.

The recovery baseline at `0dea8bb` contained five entities, four enums, three Spring Data repositories, and 33 passing tests (24 domain and nine PostgreSQL integration). Phase 1 ended with 34 passing tests after the lead attribution fix. Phase 2 added transactional service and engineer management, development-only management APIs, versioned Flyway migrations, Hibernate schema validation, and PostgreSQL Testcontainers. Its clean Java 21 build passed 51 tests against PostgreSQL 17. Phase 3 added opt-in monitoring, revision-checked results, atomic outage/recovery events, and database-enforced unresolved incident uniqueness. Its clean Java 21 build passed 74 tests. Phase 4 added paginated incident reads, immutable timelines, authorization-ready lifecycle mutations, and optional report APIs. Its clean Java 21 build passed 89 tests. Phase 5 connected trusted identity to Spring Security and added account provisioning, revocable sessions, CSRF, and last-administrator protection. Its clean Java 21 build passed 101 tests. Phase 6 adds the void. dashboard for service health, incident operations, reports, engineer management, and account settings. The public shell and assets use a same-origin content security policy. Operational API calls still enforce session authentication, CSRF, and current roles. The protected monitoring status endpoint returns only whether scheduling is enabled. The clean Java 21 build passed 103 tests, and the packaged workflow was verified in Chromium against disposable PostgreSQL. Phase 6.1 refined the frontend and extended packaged verification to Firefox. Phase 7.1 passed 104 Java tests and verified fresh bootstrap, real monitoring and persistent incident workflows in an isolated Compose stack. Phase 7.2 covers the separately approved publication of v1.0.0. See the [roadmap](ROADMAP.md) for release status and [local release verification](docs/release/verification.md) for the deployment evidence.

---

# 21. Autonomous Micro-Commit Policy

## 21.1 Commit Authorization

Approval of a milestone authorizes local Git commits for completed work within that milestone. Routine local commits need no separate approval. Remote pushes, force-pushes, history rewriting, and destructive Git operations require separate approval.

## 21.2 Micro-Commit Strategy

Create small, atomic, logically independent commits as work is completed. Examples include application use cases, repository queries, related endpoints, domain fixes, migrations, security changes, tests, and documentation. Commit implementation and its corresponding tests together when they form a single change. Each commit must have a coherent purpose.

## 21.3 Pre-Commit Verification

Review the staged diff, run relevant compilation checks and tests, and confirm the change satisfies its purpose while preserving domain invariants. Stage only the intended files and check for credentials, generated artifacts, and unrelated changes. Commit only code that passes the relevant checks. Run the complete suite at the end of each milestone.

## 21.4 Commit Messages

Use Conventional Commits with meaningful scopes and imperative descriptions. Examples include `fix(domain): separate assignment actor from assignee`, `feat(persistence): enforce one unresolved incident per service`, and `docs(architecture): document transaction boundaries`.

## 21.5 Git Safety

Use explicit paths for staging. Preserve unrelated modifications and keep credentials and sensitive configuration out of Git. Amending commits requires explicit approval. Use truthful authorship and commit dates. Stop and report unexpected Git conflicts or potentially destructive operations.

## 21.6 Milestone Reporting

Report local commit hashes and messages, delivered changes, test results, remaining issues and technical debt, final worktree status, and the recommended next milestone.

---

# 22. Mandatory Pre-Implementation Checklist

Before proposing code, confirm:

### Domain

- Which entity owns the behavior?
- Does the operation preserve its invariants?
- Is this a valid lifecycle transition?
- Does it require a significant event?
- Does it affect historical records?
- Does it create an unauthorized new business rule?

### Architecture

- Is this domain logic or application orchestration?
- Is infrastructure leaking into entities?
- Does this require a database transaction?
- Could concurrent requests violate the rule?
- Does it introduce an unnecessary dependency?

### Validation

- Are request DTOs validated?
- Are domain contracts preserved?
- Are invalid operations rejected before mutation?
- Is HTTP error handling kept outside entities?

### Testing

- What successful behavior must be tested?
- What invalid transition must be tested?
- What edge case might be overlooked?
- Does persistence require integration testing?
- Is concurrency relevant?

### Scope

- Is this part of the approved MVP?
- Is this change explicitly authorized?
- Are the affected files relevant to the approved milestone?
- Are there unresolved decisions to discuss first?

---

# 23. Final Agent Rules

These rules take priority when an agent is uncertain about expected behavior.

1. Never assume prior conversational context exists.
2. Read `AGENTS.md` before working.
3. Inspect the implementation before proposing changes.
4. Preserve the distinction between Service health and Incident lifecycle.
5. Three consecutive failures trigger a qualifying outage.
6. A successful check resets the consecutive-failure counter.
7. One Service may have only one unresolved Incident.
8. New incidents start `OPEN`.
9. Lifecycle order is `OPEN -> ACKNOWLEDGED -> WORKING -> RESOLVED`.
10. Lead assignment directly causes `WORKING`.
11. Self-assignment is allowed.
12. Resolution is manual and requires `WORKING` and an assigned lead.
13. Resolution does not require the service to be healthy.
14. Recovery never automatically resolves an incident.
15. Genuine repeated outage/recovery cycles may be recorded on one unresolved incident.
16. Duplicate monitoring observations must not create duplicate transition events.
17. A later new outage after resolution creates a new incident.
18. Events preserve completed significant historical facts.
19. Incident reports are optional.
20. Historical records must not be silently deleted or rewritten.
21. Domain entities enforce their own valid state.
22. Use Guava Preconditions for domain contracts under the current policy.
23. Do not introduce custom domain exception classes without approval.
24. Use DTO validation for incoming requests.
25. Do not expose unrestricted JPA setters.
26. Keep monitoring orchestration outside the domain entities.
27. Keep lifecycle behavior inside Incident.
28. Respect transaction boundaries and concurrency requirements.
29. Do not implement undecided features without approval.
30. Obtain explicit milestone approval and work autonomously within its scope. Follow §21 for local commits and preserve the separate approval requirements in §1.2.

**When in doubt, preserve established domain behavior, explain the uncertainty, and ask for a design decision rather than inventing one.**

---

# 24. Quick Project Mental Model

The complete MVP can be summarized as:

```text
Administrator registers Service
            |
            v
Service becomes eligible for monitoring
            |
            v
Scheduled health checks
            |
            +---- SUCCESS
            |        |
            |        v
            |     HEALTHY
            |     failures = 0
            |
            +---- FAILURE
                     |
                     v
               failures += 1
                     |
                     v
               failures >= 3?
                     |
                     YES
                     |
                     v
                 UNHEALTHY
                     |
                     v
          Unresolved Incident exists?
                 /         \
               YES          NO
                |            |
                v            v
          Use existing    Create Incident
            Incident      status = OPEN
                |            |
                |        event = CREATED
                |            |
                +------.-----+
                       |
                       v
                Engineer acknowledges
                       |
                       v
                   ACKNOWLEDGED
                       |
                       v
                Assign lead engineer
                       |
                       v
                     WORKING
                       |
                       |
          Monitoring continues independently
                       |
             Service may recover
                       |
                       v
              SERVICE_RECOVERED
                       |
                       |
               Incident remains
                 unresolved
                       |
                       v
              Human resolves
                       |
                       v
                    RESOLVED
                       |
                       v
              Preserve history
                       |
                       v
         Later genuine new outage?
                       |
                       v
               Create new Incident
```

This document defines the intended system, not a promise that every component is already implemented.

**Implement this design incrementally within explicitly approved milestones.**
