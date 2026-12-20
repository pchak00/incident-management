<picture>
  <source media="(prefers-color-scheme: dark)" srcset="src/main/resources/static/void/assets/wordmark-on-dark.svg">
  <img src="src/main/resources/static/void/assets/wordmark-on-light.svg" alt="void." width="128">
</picture>

# Service monitoring and incident response

void. is a self-hosted Java application that checks approved HTTP endpoints, opens incidents after consecutive failures, and records how engineers respond. The same-origin dashboard shows live health, incident activity, and optional incident reports.

[![void. overview showing the Product Catalog API outage](docs/release/screenshots/overview.png)](docs/release/screenshots/overview.png)

[Recovery timeline](docs/release/screenshots/recovery.png) · [Resolved incident report](docs/release/screenshots/report.png) · [Mobile dashboard](docs/release/screenshots/incident-mobile.png)

## Quick start

Use Docker Engine 28 or newer, the Docker Compose plugin with `up --wait` support, OpenSSL, and a non-root host account with Docker access. Run these Bash commands from the repository root. Choose your own administrator email. The app uses `127.0.0.1:8081` by default. Set `VOID_PORT` before starting if that port is in use.

```bash
export VOID_UID="$(id -u)" VOID_GID="$(id -g)"
export VOID_SECRETS_DIR="${XDG_CONFIG_HOME:-$HOME/.config}/void-local"
export VOID_ADMIN_EMAIL=operator@example.org
install -d -m 700 "$VOID_SECRETS_DIR"
(umask 077; set -C
 openssl rand -hex 32 > "$VOID_SECRETS_DIR/database-password" &&
 openssl rand -hex 24 > "$VOID_SECRETS_DIR/administrator-password")
docker compose --env-file /dev/null -p void-local \
  -f compose.release.yaml -f compose.bootstrap.yaml up -d --build --wait
```

Open `http://127.0.0.1:8081` and sign in with the email above. Transfer the administrator password from its protected file into a password manager. The startup overlay provisions exactly one initial administrator. The files are owner-readable, and Compose mounts them read-only. The app runs with your non-root UID/GID so it can read those mounts without broadening permissions. [Docker Compose secret permissions](https://docs.docker.com/reference/compose-file/services/#secrets)

After confirming sign-in, recreate the app **without** the bootstrap overlay. Keep the database password file for ordinary startup.

```bash
docker compose --env-file /dev/null -p void-local -f compose.release.yaml up -d --wait
```

Keep the variables exported in the shell you use for Compose. The ordinary stack uses a project-scoped PostgreSQL volume and a private database network. PostgreSQL has no host port. The app listens on its container interface, and Docker publishes its HTTP port on host loopback only. The Compose configuration explicitly permits the local HTTP session cookie. The application’s default cookie setting is Secure. [Docker port publishing](https://docs.docker.com/engine/network/port-publishing/)

## Controlled outage demo

Start the optional overlay after initialization.

```bash
docker compose --env-file /dev/null -p void-local \
  -f compose.release.yaml -f compose.demo.yaml up -d --build --wait
```

1. In **Services**, register **Product Catalog API** with URL `http://catalog.demo.test:8080/health` and a **2-second** interval. Wait for **Healthy**.
2. Run the outage command below. After three failed observations, **Incidents** shows one open incident.
3. Acknowledge it, then assign yourself or an eligible responder as lead.
4. Run the recovery command. The service returns to **Healthy** and the timeline records recovery. The incident stays **Working**.
5. Resolve manually and write a report describing the impact, response, and follow-up.

```bash
# Outage
docker compose --env-file /dev/null -p void-local \
  -f compose.release.yaml -f compose.demo.yaml exec -T demo touch /tmp/void-demo-outage

# Recovery
docker compose --env-file /dev/null -p void-local \
  -f compose.release.yaml -f compose.demo.yaml exec -T demo rm -f /tmp/void-demo-outage
```

The demo endpoint and its controls stay on the internal network. Only the demo overlay enables monitoring and allowlists that exact URL. Dashboard health, timeline events, and reports come from the application workflow and database.

## Engineering decisions

**Stack:** Java 21, Spring Boot 4.1.4, Spring Security, Spring Data JPA, PostgreSQL 17, Flyway, Maven Wrapper, JUnit, Testcontainers, JaCoCo, and Docker Compose. The frontend uses native browser modules and locally served assets. [Design contract](DESIGN.md)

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

- **Monitoring:** A bounded, zero-queue worker pool defers excess work and keeps at most one check in flight per service. A check captures an immutable configuration revision. Results from a stale configuration are discarded before any update.
- **Concurrency:** A qualifying failure updates health and creates or advances an incident atomically. Monitoring locks the service before the incident. A PostgreSQL partial unique index enforces at most one unresolved incident per service.
- **Incident lifecycle:** `OPEN → ACKNOWLEDGED → WORKING → RESOLVED`. Service recovery and manual resolution are independent. Repeated outages can add events to the same unresolved incident.
- **Authorization:** Writes obtain the actor from the session and validate current roles under transaction locks. Password changes and resets advance a persisted credential revision, invalidating prior sessions. Bootstrap, role replacement, and provisioning serialize on a singleton row to protect the last provisioned administrator.
- **HTTP boundary:** Same-origin sessions, CSRF on writes, BCrypt hashes, and RFC 9457 errors. Monitoring follows an operator allowlist, rejects redirects and local infrastructure addresses that are disallowed, and uses a bounded request deadline. [Operator reference](docs/development.md#run-monitoring)

## Tests and API

```bash
./mvnw -B -ntp clean verify
VOID_IMAGE=void:ci python3 scripts/smoke-compose.py
```

- The full build runs **104 tests** against isolated PostgreSQL Testcontainers. JaCoCo reports **92.5% line coverage** and **67.3% branch coverage**, with no package exclusions. Open `target/site/jacoco/index.html` after the build.
- The Compose smoke test uses a disposable stack, verifies lifecycle and report persistence, and exercises bootstrap and ordinary startup. The GitHub Actions workflow also builds the image and uploads test and coverage reports. [Release verification](docs/release/verification.md)
- [OpenAPI 3.1 specification](docs/api/openapi.yaml) covers session and CSRF setup, service and engineer management, incidents, timelines, reports, and monitoring status. [Host development, browser verification, and migration guidance](docs/development.md)

## Shutdown and troubleshooting

```bash
docker compose --env-file /dev/null -p void-local -f compose.release.yaml stop
docker compose --env-file /dev/null -p void-local -f compose.release.yaml up -d --wait
```

Include `-f compose.demo.yaml` in both commands if the demo is active. Use `down` with the same files to remove containers and project networks while retaining data. Keep the volume and protected database password together.

| Symptom | Check |
|---|---|
| Port is taken | Export `VOID_PORT` with a free host port, rerun `up`, and use that port in the browser. |
| Bootstrap fails after first use | Use ordinary startup with only `compose.release.yaml`. A repeat bootstrap is rejected. |
| Secret file is unreadable | Check UID/GID, file mode `0600` or `0400`, and that the directory is accessible to Docker. |
| Service stays Unknown | Verify that the demo overlay is enabled and that the registered URL exactly matches the approved endpoint. |
| Container fails to become healthy | Run `docker compose` with the same project and files plus `logs app postgres`. Check readiness and secret mount paths. |

## Operational limitations

The release target is a **local, single-instance** portfolio deployment. Before any public deployment, establish TLS with Secure cookies, exact origin handling, bounded login throttling at controlled ingress, least-privilege database roles, and outbound network restrictions. The local Compose database role owns its dedicated cluster. [Release security and historical credential remediation](docs/release/security.md)
