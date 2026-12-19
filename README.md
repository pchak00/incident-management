# Incident Management Platform

A Spring Boot modular monolith for monitoring services and managing incidents. The current implementation includes the domain model, PostgreSQL persistence, and local management APIs for services and engineers. [ROADMAP.md](ROADMAP.md) tracks the remaining v1.0 work.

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

## Run the local management API

Use an empty PostgreSQL database or one that has already been adopted by Flyway. For a pre-existing database, follow the adoption procedure below before starting the Phase 2 application against it.

Set `DB_PASSWORD` in the application process environment and configure datasource overrides if using a separate local database. Build with the wrapper and enable the profile explicitly.

```bash
./mvnw -B package
java -jar target/incident-management-0.0.1-SNAPSHOT.jar --spring.profiles.active=local-management
```

The app binds to loopback by default. The `local-management` profile enforces IPv4 loopback and enables the unauthenticated management routes at `http://127.0.0.1:8080`. Without that profile the management routes are absent. Keep this profile local and avoid forwarding or proxying the port. It accepts the local host and same-origin browser requests. A stored engineer role carries no authority until authentication is implemented. This milestone stores health-check URLs without contacting them.

### Management endpoints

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
- Service registration defaults to an active service with a 30-second interval, `UNKNOWN` health, and zero failures. A service response includes its ID, configuration, activation flag, health status, and failure count. PATCH leaves omitted properties unchanged, rejects explicit nulls, and accepts an empty object as a no-op. URL and activation changes preserve prior health and failure evidence.
- Engineer responses include ID, name, position, email, and roles. Registration trims and lowercases email using `Locale.ROOT`, starts with an empty role set, and returns 409 for a duplicate identity. A role update replaces the whole set.
- Request errors use `application/problem+json` with `type`, `title`, `status`, `detail`, and `instance`. Validation responses add `errors` with field and message. Expect 400 for invalid input, 404 for missing resources, and a generic 500 for unexpected failures.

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

4. After verifying V1 equivalence, run an explicit Flyway `baseline` at version `1` on the restored database, then `migrate` and `validate`. Start the application against that restore and verify row counts, reports, and management reads before repeating the reviewed procedure on the intended database. Baseline records the verified starting point. It does not create or repair the V1 schema. Keep automatic baselining disabled. [Flyway baseline reference](https://documentation.red-gate.com/flyway/reference/commands/baseline)

## Rotate an existing development database password

1. Confirm the existing named volume is attached and make a protected backup. Stop clients that use the database and start the Compose PostgreSQL service with that same volume.
2. Open an interactive session with `docker compose exec postgres sh -c 'exec psql -X -U "$POSTGRES_USER" -d "$POSTGRES_DB"'`. Confirm the role with `\conninfo`, then run `\password` and enter the new password at the prompts. If the configured role cannot connect, use an already authorized database administrator to rotate the intended role.
3. Update the ignored `.env` and the environment of each client. Restart the clients. Use a new password-authenticated TCP connection through the published port to verify the replacement works and the old credential is rejected. Rotate any reuse separately.

The PostgreSQL image uses `POSTGRES_PASSWORD` when initializing an empty data directory. Keep the existing volume during rotation. [PostgreSQL psql reference](https://www.postgresql.org/docs/17/app-psql.html) · [PostgreSQL Docker image](https://hub.docker.com/_/postgres)
