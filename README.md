# void.

A Spring Boot modular monolith for monitoring services and managing incidents. The same-origin dashboard covers service health, incident response, reports, engineer management, and account settings. [ROADMAP.md](ROADMAP.md) tracks the remaining v1.0 work.

## Local development

Use JDK 21, Docker with Compose, and the Maven Wrapper. Create a private `.env` from `.env.example` if you need a new local file. Set `DB_PASSWORD` using a trusted local editor and restrict the file's permissions to your account. Use a unique password. Follow the rotation procedure below for an existing database with a previously exposed password.

```bash
./mvnw -v
docker compose config --quiet
docker compose up -d postgres
```

Compose reads `.env` for interpolation and publishes PostgreSQL on `127.0.0.1:5432`. Set `DB_PASSWORD` separately in the environment of the host process that runs Spring Boot, for example through your IDE's local run configuration. The database name and role are defined in `compose.yaml` and `src/main/resources/application.properties`.

## Verify against isolated PostgreSQL

Run `./mvnw -B clean verify` with Docker running. Testcontainers starts disposable PostgreSQL 17 instances and Spring supplies their connection details. Flyway migrates each fresh test database and Hibernate validates it before the tests run. Repository tests roll back their transactions. Tests that exercise committed writes clean up their fixtures in the isolated databases.

## Run the dashboard and local API

Use an empty PostgreSQL database or one that has already been adopted by Flyway. For a pre-existing database, follow the adoption procedure below before starting the Phase 2 application against it.

Set `DB_PASSWORD` in the application process environment and configure datasource overrides if using a separate local database. Build with the wrapper and enable the profile explicitly.

```bash
./mvnw -B package
java -jar target/incident-management-0.0.1-SNAPSHOT.jar --spring.profiles.active=local-management
```

The app binds to loopback by default. The `local-management` profile forces IPv4 loopback and allows the session cookie over local HTTP at `http://127.0.0.1:8080`. All profiles require authentication for operational APIs. Keep the local profile on the host without forwarding or proxying its port. Service registration and updates store configuration without making outbound requests. Monitoring is separately enabled.

Open [http://127.0.0.1:8080](http://127.0.0.1:8080) and sign in with a provisioned account. Bootstrap the first administrator below if the database is new. An administrator can register engineers, assign roles, provision accounts, and configure services. Responders can read operational data and perform their permitted incident and report actions. An account without operational roles can still manage its password and sign out.

The dashboard uses the existing session cookie and CSRF API. It refreshes operational data about every five seconds in visible tabs. The synchronization timestamp marks the most recent successful refresh shown on screen. Counts use server pagination totals. A service may be inactive or have unknown or previously recorded health while monitoring is disabled. Administrator configuration still controls which exact endpoints monitoring may reach.

The browser interface lives in `src/main/resources/static` and requires no separate build. [DESIGN.md](DESIGN.md) defines the visual contract. [Reference mockups](docs/design/reference/) and [packaged browser captures](docs/design/verification/) stay outside the JAR. IBM Plex Mono and its license are hosted locally.

### Verify in Chromium and Firefox

After packaging, install Playwright and both browsers in a temporary directory. This browser check starts its own PostgreSQL 17 container with ephemeral storage, launches the JAR and a controlled HTTP endpoint, exercises the dashboard, and captures screenshots. Set `VOID_BROWSER=firefox` to run Firefox. The optional second argument sets the screenshot directory.

```bash
browser_tools=$(mktemp -d)
npm install --prefix "$browser_tools" playwright
"$browser_tools/node_modules/.bin/playwright" install chromium firefox
PLAYWRIGHT_MODULE="$browser_tools/node_modules/playwright" \
  node src/test/browser/dashboard.cjs target/incident-management-0.0.1-SNAPSHOT.jar /tmp/void-screenshots
```


### Bootstrap the first administrator

Bootstrap is disabled by default. Use a fresh database or a reviewed Flyway upgrade. In a protected directory outside the repository, create a regular password file with mode `0400` or `0600`. Enter a unique password without placing it in command arguments, shell history, or application properties. Passwords require at least 12 Unicode code points and at most 72 UTF-8 bytes.

```bash
java -jar target/incident-management-0.0.1-SNAPSHOT.jar \
  --spring.profiles.active=local-management \
  --incident.bootstrap.enabled=true \
  --incident.bootstrap.email=operator@example.org \
  --incident.bootstrap.name=Operator \
  --incident.bootstrap.position=Administrator \
  --incident.bootstrap.password-file=/path/to/protected-password-file
```

To link an existing engineer, supply `incident.bootstrap.existing-engineer-id` and their matching email. The engineer must already have ADMIN. Successful bootstrap creates one account and closes initialization in the database. Remove the bootstrap settings and secret file after it succeeds. Re-enabling bootstrap after completion fails startup and does not replace any account.

### Authentication endpoints

| Method and path | Contract |
|---|---|
| GET `/api/auth/csrf` | Returns the CSRF token and its `headerName` for the current session |
| POST `/api/auth/login` | Form body with `email` and `password`. Returns 204 on success and a generic 401 for invalid credentials |
| POST `/api/auth/logout` | Invalidates the session and returns 204 |
| GET `/api/auth/me` | Returns the authenticated engineer and their current roles |
| POST `/api/auth/change-password` | JSON with `currentPassword` and `newPassword`. Returns 204 and invalidates prior sessions |
| POST `/api/engineers/{id}/account` | ADMIN provisions an existing engineer with JSON `password`. Returns 201, or 409 if already provisioned |
| POST `/api/engineers/{id}/account/reset-password` | ADMIN resets a provisioned account with JSON `password`. Returns 204 and revokes prior sessions |

Keep the session cookie, fetch `/api/auth/csrf`, and send the returned token in its named header for every state-changing request, including login and logout. Fetch a fresh token after login, after logout, and before signing in again after a password change or expired session. If a revoked cookie causes the first token request to return 401, discard the cookie and fetch a token in a new session. Login regenerates the session ID. Missing or invalid CSRF tokens return 403 before the write runs. Authentication and authorization errors return ProblemDetail JSON. Session inactivity defaults to 30 minutes and is configurable through `server.servlet.session.timeout`. Cookies are HttpOnly and SameSite=Lax, with Secure enabled by default. Phase 5 uses server-side sessions and a separate account per engineer. Password hashes use BCrypt. Only Actuator health is exposed.

The API accepts the local hostnames by default and requires matching browser origins. A deliberately configured deployment can set the exact host list through `incident.security.allowed-hosts`. Keep the application outside public internet exposure. A release deployment still needs HTTPS configuration and login-abuse protection, which is not built into this milestone. [Spring Security CSRF guidance](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html)

### Management endpoints

`GET /api/monitoring/status` returns only `{"enabled":true}` or `{"enabled":false}` to an ADMIN or RESPONDER. The flag describes scheduler configuration. It carries no endpoint allowlists or evidence of successful checks.

| Method and path | Input | Success |
|---|---|---|
| `POST /api/services` | `serviceName`, `serviceUrl`, optional `checkIntervalSeconds` | 201 with `Location` and service |
| `GET /api/services` | Pagination, optional `active` and `status` | 200 with service page |
| `GET /api/services/{id}` | Positive ID | 200 with service |
| `PATCH /api/services/{id}` | Any of `serviceName`, `serviceUrl`, `checkIntervalSeconds` | 200 with updated service |
| `POST /api/services/{id}/activate` | Positive ID | 200 with active service |
| `POST /api/services/{id}/deactivate` | Positive ID | 200 with inactive service |
| `POST /api/engineers` | `engineerName`, `engineerPosition`, `email` | 201 with `Location` and engineer |
| `GET /api/engineers` | Pagination | 200 with engineer page |
| `GET /api/engineers/{id}` | Positive ID | 200 with engineer |
| `PUT /api/engineers/{id}/roles` | `{"roles":["ADMIN","RESPONDER"]}` or `{"roles":[]}` | 200 with replacement roles |

- Lists accept zero-based `page` and `size` from 1 to 100, defaulting to 20. Sorting supports `id,asc` (default) and `id,desc`. Pages return `items`, `page`, `size`, `totalElements`, and `totalPages`. Service status accepts `UNKNOWN`, `HEALTHY`, `FAILING`, and `UNHEALTHY`.
- Service registration defaults to an active service with a 30-second interval, `UNKNOWN` health, and zero failures. A service response includes its ID, configuration, activation flag, health status, and failure count. PATCH leaves omitted properties unchanged, rejects explicit nulls, and accepts an empty object as a no-op. Activation and interval changes preserve health evidence. A changed URL clears unconfirmed observations and preserves a confirmed outage until the new endpoint succeeds.
- Engineer responses include ID, name, position, email, and roles. Administrators can request `includeAccountStatus=true` on the engineer list to include the boolean `accountProvisioned` and select the applicable account action. Registration trims and lowercases email using `Locale.ROOT`, starts with an empty role set, and returns 409 for a duplicate identity. A role update replaces the whole set.
- Request errors use `application/problem+json` with `type`, `title`, `status`, `detail`, and `instance`. Validation responses add `errors` with field and message. Expect 400 for invalid input, 404 for missing resources, and a generic 500 for unexpected failures.

## Incident and report endpoints

Incident, report, service, and engineer routes require a valid authenticated session in every profile. `IncidentCaller` uses the engineer ID from the authenticated principal. A target assignee ID is accepted on assignment. Actor IDs, identity headers, and role headers do not establish identity.

| Method | Path | Successful response |
|---|---|---|
| GET | `/api/incidents` | 200 with the incident page |
| GET | `/api/incidents/{id}` | 200 with incident details and report availability |
| GET | `/api/incidents/{id}/events` | 200 with a chronological page of immutable events |
| POST | `/api/incidents/{id}/acknowledge` | 200 with the acknowledged incident |
| POST | `/api/incidents/{id}/assign` | 200 with the working incident. Body is `{"assigneeId": 42}` |
| POST | `/api/incidents/{id}/resolve` | 200 with the resolved incident |
| GET | `/api/incidents/{id}/report` | 200 with report content, author, and timestamps |
| POST | `/api/incidents/{id}/report` | 201 with report and `Location`. Body is `{"content": "Findings"}` |
| PUT | `/api/incidents/{id}/report` | 200 with edited report. Body is `{"content": "Updated findings"}` |

Lists accept `status`, `serviceId`, `unresolvedOnly=true`, and `leadEngineerId` as optional filters. They order by creation time and ID descending. Timelines order by creation time and ID ascending. Both use zero-based `page`, `size` defaulting to 20, a maximum of 100, and the existing page metadata. Incident detail includes a current service health snapshot. System events omit human attribution. A human event attributes the actual caller, including the administrator who performed a lead assignment.

| Operation | Permission |
|---|---|
| Read services, engineers, incidents, timelines, and reports | RESPONDER or ADMIN |
| Acknowledge or create a report | RESPONDER or ADMIN |
| Manage services and engineers, provision accounts, or reset passwords | ADMIN |
| Assign a lead | ADMIN. The assignee must have RESPONDER or ADMIN. Self-assignment is allowed |
| Resolve | ADMIN or the assigned lead with a current response role |
| Edit a report | Original author with a current response role, including an administrator who authored it |

ADMIN alone has response permissions. Engineers without roles can authenticate and change their own password. Requests load current persisted roles and the credential revision. Password changes and resets advance that revision, so older sessions fail on their next request. Privileged writes recheck roles under Engineer locks. Monitoring locks Service then Incident. Incident and report commands lock Incident then Engineer rows by ascending ID. Service configuration locks Service then the administrator. Bootstrap, role replacement, and provisioning take the singleton authentication-state lock before Engineer rows. Engineers without accounts do not count toward the last-administrator rule.

Reports are optional plain text, limited to 20,000 Unicode code points. They can be created and edited after resolution and preserve the original author and creation time. Report writes append no timeline events. Manual resolution remains allowed during unhealthy service operation. Invalid inputs return `400`, denied permissions or an ineligible lead return `403`, missing resources return `404`, and lifecycle or duplicate report conflicts return `409`.

## Run monitoring

Monitoring is disabled by default. For a local health endpoint you operate, enable the scheduler explicitly and allowlist that exact endpoint. The management profile below is optional if the service is already registered.

```bash
java -jar target/incident-management-0.0.1-SNAPSHOT.jar \
  --spring.profiles.active=local-management \
  --incident.monitoring.enabled=true \
  '--incident.monitoring.trusted-internal-endpoints[0]=http://127.0.0.1:9090/health'
```

Register the same URL through the service API. Use `incident.monitoring.allowed-endpoints` for approved public endpoints and `incident.monitoring.trusted-internal-endpoints` for specifically approved private or loopback endpoints. Enabled monitoring requires a nonempty allowlist. Both lists use exact URLs after canonicalizing scheme, host, default port, and the empty path. Paths are case-sensitive. Use simple ASCII paths. Query strings, URL credentials, fragments, wildcards, and ambiguous or escaped paths are unsupported.

| Property under `incident.monitoring` | Default | Allowed range |
|---|---|---|
| `poll-delay` | `1s` | `100ms` to `30s` |
| `workers` | `8` | 1 to 32 |
| `connection-timeout` | `2s` | `100ms` to `10s` |
| `request-deadline` | `5s` | `100ms` to `30s` |

Run **one monitoring instance** per installation. The scheduler uses in-memory timing, one in-flight check per service, and a zero-queue worker pool. Services become eligible at startup, registration, or reactivation, and wait for the configured interval after a completed check. The oldest due checks are submitted first. Capacity shortages defer work. Database health, incidents, and timelines survive a restart.

The Java HTTP client uses GET, normal TLS verification, and a direct connection without proxy, cookies, credentials, or redirects. It closes the response body as soon as headers arrive. HTTP 2xx succeeds. Other HTTP statuses and connection, DNS, TLS, deadline, and network I/O failures count as failed observations. Blocked or invalid destinations, cancellation, local capacity shortages, and internal errors leave health unchanged.

The policy checks resolved addresses before each request and blocks link-local, metadata, and other disallowed address ranges. An approved DNS name must be controlled and trusted by the operator. The Java HTTP client can resolve the name again, so the address check does not prevent DNS rebinding on its own. Restrict outbound network traffic at deployment to the intended destinations and keep arbitrary internet URLs outside the v1.0 monitoring model. [OWASP SSRF prevention guidance](https://cheatsheetseries.owasp.org/cheatsheets/Server_Side_Request_Forgery_Prevention_Cheat_Sheet.html)

The processor rechecks activation, URL, and revision under a Service row lock after network execution. An already dispatched request may finish after a configuration change, but its stale result cannot change health or incident history. The third consecutive failure opens an incident with `CREATED`. Recovery and renewed outages append events to the unresolved incident. Manual resolution during continuous failure does not create an immediate replacement.

Micrometer records check attempts, result categories, stale results, deferrals, active workers, latency, and incident creation with bounded labels. Logs record incident creation and unexpected failures without logging endpoint URLs or response bodies.

## Adopt Flyway on an existing database

Fresh databases run the migrations automatically. For a database previously managed by Hibernate, schedule the change and rehearse it on an isolated restore first. Keep the original volume intact.

1. Stop application writers, make a protected backup, and verify that it restores. Include PostgreSQL large objects so report content is retained.
2. Compare the restored schema with a fresh database migrated to version 1 using schema-only dumps. Verify tables, column types and defaults, identity sequences, foreign keys, uniqueness, indexes, and checks in [V1](src/main/resources/db/migration/V1__initial_domain_schema.sql). Reconcile differences with reviewed, data-preserving SQL. In particular, V2 expects the existing exact-email constraint to be named `engineers_email_key`. Hibernate validation alone does not establish constraint equivalence.
3. Identify conflicting email identities before V2. PostgreSQL must provide the ICU root collation `und-x-icu`, which is available in the project image. The query below reports only the number of conflict groups. Resolve each group with the database owner while preserving engineer IDs and historical references. V2 fails if conflicts remain and leaves existing email spellings and records intact.

   ```sql
   SELECT count(*)
   FROM (
       SELECT 1 FROM engineers
       GROUP BY lower(btrim(email) COLLATE "und-x-icu") HAVING count(*) > 1
   ) AS duplicate_identities;
   ```

4. Review unresolved incident conflicts using the procedure below. After verifying V1 equivalence, run an explicit Flyway `baseline` at version `1` on the restored database, then `migrate` and `validate`. Start the application against that restore and verify row counts, reports, and management reads before repeating the reviewed procedure on the intended database. Baseline records the verified starting point. It does not create or repair the V1 schema. Keep automatic baselining disabled. [Flyway baseline reference](https://documentation.red-gate.com/flyway/reference/commands/baseline)

### Reconcile unresolved incidents before V4

V3 adds `monitoring_revision` with an initial value of zero. V4 deliberately fails if a service already has multiple `OPEN`, `ACKNOWLEDGED`, or `WORKING` incidents. V5 adds an index for newest-first incident pages. V6 creates authentication accounts and the bootstrap and administrator guard row. Run this diagnostic on the restored database before upgrading to V4.

```sql
SELECT service_id, array_agg(id ORDER BY created_at, id) AS incident_ids
FROM incidents
WHERE status IN ('OPEN', 'ACKNOWLEDGED', 'WORKING')
GROUP BY service_id
HAVING count(*) > 1;
```

With the incident owners, identify the valid active incident and reconcile the others through an authorized, audited procedure that preserves history and observes the incident lifecycle. Verify the diagnostic returns no rows before retrying Flyway. The index permits any number of resolved incidents.

## Rotate an existing development database password

1. Confirm the existing named volume is attached and make a protected backup. Stop clients that use the database and start the Compose PostgreSQL service with that same volume.
2. Open an interactive session with `docker compose exec postgres sh -c 'exec psql -X -U "$POSTGRES_USER" -d "$POSTGRES_DB"'`. Confirm the role with `\conninfo`, then run `\password` and enter the new password at the prompts. If the configured role cannot connect, use an already authorized database administrator to rotate the intended role.
3. Update the ignored `.env` and the environment of each client. Restart the clients. Use a new password-authenticated TCP connection through the published port to verify the replacement works and the old credential is rejected. Rotate any reuse separately.

The PostgreSQL image uses `POSTGRES_PASSWORD` when initializing an empty data directory. Keep the existing volume during rotation. [PostgreSQL psql reference](https://www.postgresql.org/docs/17/app-psql.html) · [PostgreSQL Docker image](https://hub.docker.com/_/postgres)
