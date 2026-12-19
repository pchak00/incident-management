# Roadmap to v1.0

| Milestone | Deliverables | Exit criteria |
|---|---|---|
| 1. Project recovery and baseline verification (complete) | Java 21 baseline, credential hygiene, lead attribution fix, and project documentation. | Compose validates, the clean wrapper build passes against isolated PostgreSQL 17, assignment attribution has regression coverage, and the Git index contains no credential files. Track live rotation and any history rewrite as separately authorized operations. |
| 2. Application services, persistence foundation, and management APIs (complete) | Service and engineer management, transactional use cases, validated DTOs, ProblemDetail responses, Flyway, and PostgreSQL Testcontainers. | Approved endpoints pass success, validation, missing-resource, and conflict tests. Define the trusted caller boundary and keep the APIs local until authentication is in place. |
| 3. Automated health monitoring and incident creation | Scheduled HTTP checks, transition handling, and Flyway-managed uniqueness for unresolved incidents. | PostgreSQL tests prove one unresolved incident under concurrent checks, atomic timeline changes, repeated outage and recovery cycles, and no replacement during continuous failure. |
| 4. Incident management workflows | Incident reads, timeline, acknowledgement, lead assignment, manual resolution, and optional reports under the approved policy. | Workflow tests verify lifecycle and actor attribution, competing commands preserve history, and resolution succeeds while the service is unhealthy. |
| 5. Authentication and authorization | Spring Security sessions, authenticated engineer identity, and permission enforcement. | Tests cover authorized, unauthenticated, and forbidden operations, principal-derived actors, and CSRF protection for browser writes. |
| 6. Minimal frontend dashboard | Same-origin views for service health, incidents, and incident timelines, with authorized incident actions. | A signed-in user can complete their approved workflow through the dashboard and gets clear loading and error states. |
| 7. Testing, containerization, CI and portfolio release | Testcontainers coverage, GitHub Actions, Compose deployment, OpenAPI, and a documented demo. | A clean clone builds in CI, starts the stack with documented steps, and can demonstrate detection, response, recovery, and resolution using the published API contract. |

Phase 2 introduced Testcontainers. OpenAPI remains scheduled for the release milestone. Review each milestone's scope and unresolved policies before implementation.
