<picture>
  <source media="(prefers-color-scheme: dark)" srcset="src/main/resources/static/void/assets/wordmark-on-dark.svg">
  <img src="src/main/resources/static/void/assets/wordmark-on-light.svg" alt="void." width="128">
</picture>

# Service monitoring and incident response

void. is a self-hosted platform that checks approved HTTP endpoints, opens incidents after consecutive failures, and records how engineers respond. The dashboard brings service health, incident timelines, and reports together.

[![void. overview showing the Product Catalog API outage](docs/release/screenshots/overview.png)](docs/release/screenshots/overview.png)

[Recovery timeline](docs/release/screenshots/recovery.png) · [Resolved incident report](docs/release/screenshots/report.png) · [Mobile dashboard](docs/release/screenshots/incident-mobile.png)

[![Verify void.](https://github.com/pchak00/incident-management/actions/workflows/verify.yml/badge.svg?branch=main)](https://github.com/pchak00/incident-management/actions/workflows/verify.yml)

**104 tests** · **92.51% line coverage** · **67.30% branch coverage** · **28 documented API operations**

## Quick start

Use Linux with Bash, GNU coreutils, `flock`, OpenSSL, Docker Engine 28+, and the Docker Compose plugin with `up --wait` support. Run as a non-root user with Docker access. See the [deployment guide](docs/deployment.md) for setup and manual Compose commands.

```bash
git clone https://github.com/pchak00/incident-management.git
cd incident-management
./start.sh
```

Open [http://127.0.0.1:8081](http://127.0.0.1:8081) and sign in as `admin@void.local`. Run the following command in a private terminal to show the generated initial password.

```bash
./start.sh --password
```

Use the new password if you later change it in **Account**. To choose a different email at first setup or use another host port, set `VOID_ADMIN_EMAIL` or `VOID_PORT`. For example, use `VOID_PORT=8082 ./start.sh` if port 8081 is occupied.

Run `./stop.sh` to stop the stack. Run `./start.sh` again to resume with the same data and credentials.

## Controlled outage demo

1. Run `./demo.sh enable` and sign in again if the application restarted.
2. In **Services**, register **Product Catalog API** at `http://catalog.demo.test:8080/health` with a **2-second** interval. Wait for **Healthy**.
3. Run `./demo.sh outage`. After three failed checks, open the new incident under **Incidents**. Acknowledge it and assign yourself or an eligible responder as lead.
4. Run `./demo.sh recover`. The service returns to **Healthy** and the timeline records recovery while the incident stays **Working**.
5. Resolve the incident manually. Use **Report** to record impact, response, and follow-up.

The demo endpoint and outage controls run inside the Compose stack. Monitoring and incident states come from real HTTP checks. [Demo and deployment details](docs/deployment.md#controlled-outage-demo)

## Core features

- Configurable HTTP checks, automated incident creation, and recovery tracking.
- Incident acknowledgement, lead assignment, manual resolution, activity timelines, and optional reports.
- Role-based service and engineer management, session authentication, CSRF protection, and administrator-managed accounts.
- Responsive, same-origin dashboard with locally hosted IBM Plex Mono, Obsidian and Porcelain themes, and keyboard-accessible controls.

## Architecture

```mermaid
flowchart LR
    Browser["Same-origin dashboard"] --> API["Spring MVC + Spring Security"]
    API --> Commands["Transactional application services"]
    Scheduler["Bounded scheduler"] --> Check["HTTP check outside the transaction"]
    Check --> Commands
    Check --> Endpoint["Operator-approved endpoint"]
    Commands --> Domain["Domain state and invariants"]
    Commands --> DB[("PostgreSQL + Flyway")]
```

- **Monitoring.** A bounded, zero-queue worker pool defers excess work and keeps at most one check in flight per service. A check captures an immutable configuration revision. Results from stale configurations are discarded before any update.
- **Concurrency.** A qualifying failure updates health and creates or advances an incident atomically. Monitoring locks the service before the incident. A PostgreSQL partial unique index enforces at most one unresolved incident per service.
- **Incident lifecycle.** Incidents move through `OPEN → ACKNOWLEDGED → WORKING → RESOLVED` independently of service health. Repeated outages can add events to the same unresolved incident.
- **Authorization.** Writes derive actors from their sessions and validate current roles under transaction locks. Password changes and resets invalidate prior sessions. A singleton database row serializes bootstrap, role replacement, and provisioning to protect the last provisioned administrator.
- **HTTP boundary.** Operational requests use same-origin sessions, CSRF on writes, BCrypt hashes, and RFC 9457 errors. Monitoring uses an operator allowlist, rejects redirects and disallowed infrastructure addresses, and sets a bounded request deadline.

[Domain model](DomainModel.md) · [Frontend design contract](DESIGN.md) · [Developer and operator reference](docs/development.md)

## Stack and verification

Java 21, Spring Boot 4.1.4, Spring Security, Spring Data JPA, PostgreSQL 17, Flyway, Maven Wrapper, JUnit, Testcontainers, JaCoCo, Docker Compose, and native browser modules.

```bash
./mvnw -B -ntp clean verify
python3 scripts/smoke-compose.py --startup-scripts
```

The Maven build runs the unit and integration suite against isolated PostgreSQL Testcontainers and writes the JaCoCo report to `target/site/jacoco/index.html`. The Compose smoke test verifies bootstrap recovery, authenticated incident workflows, and persistence through restart in a disposable stack. [Release verification and coverage details](docs/release/verification.md)

## API documentation

The [OpenAPI 3.1 specification](docs/api/openapi.yaml) covers session and CSRF setup, service and engineer management, incidents, timelines, reports, and monitoring status.

## Operational limitations

void. supports local, self-hosted operation with one application instance. Compose publishes the dashboard on loopback and keeps PostgreSQL private. Monitoring requires explicitly approved endpoints and outbound network controls. Before any internet-facing deployment, plan for TLS with Secure cookies, controlled ingress with login throttling, least-privilege database roles, and restricted egress. [Release security](docs/release/security.md)
