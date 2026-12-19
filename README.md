# Incident Management Platform

A Spring Boot modular monolith for monitoring services and managing incidents. The current implementation includes the domain model and PostgreSQL repositories. [ROADMAP.md](ROADMAP.md) tracks the remaining v1.0 work.

## Local development

Use JDK 21, Docker with Compose, and the Maven Wrapper. Create a private `.env` from `.env.example` if you need a new local file. Set `DB_PASSWORD` using a trusted local editor and restrict the file's permissions to your account. Use a unique password. Follow the rotation procedure below for an existing database with a previously exposed password.

```bash
./mvnw -v
docker compose config --quiet
docker compose up -d postgres
```

Compose reads `.env` for interpolation and publishes PostgreSQL on `127.0.0.1:5432`. Set `DB_PASSWORD` separately in the environment of the host process that runs Spring Boot, for example through your IDE's local run configuration. The database name and role are defined in `compose.yaml` and `src/main/resources/application.properties`.

## Verify against isolated PostgreSQL

Run this from the repository root in Bash. It needs Docker and OpenSSL. The test container has temporary storage and an automatically assigned loopback port. The repository tests use Spring's normal datasource configuration with environment overrides for the isolated instance.

```bash
(
  set -e
  export POSTGRES_PASSWORD
  POSTGRES_PASSWORD="$(openssl rand -hex 32)"
  test_container="$(docker run -d --rm \
    --tmpfs /var/lib/postgresql/data \
    -p 127.0.0.1::5432 \
    -e PGDATA=/var/lib/postgresql/data/pgdata \
    -e POSTGRES_DB=incident_db -e POSTGRES_USER=incident_test \
    -e POSTGRES_PASSWORD postgres:17)"
  trap 'docker stop "$test_container" >/dev/null' EXIT
  for attempt in {1..30}; do
    if docker exec "$test_container" pg_isready -q -h 127.0.0.1 -U incident_test -d incident_db; then
      break
    fi
    sleep 1
  done
  docker exec "$test_container" pg_isready -q -h 127.0.0.1 -U incident_test -d incident_db
  test_address="$(docker port "$test_container" 5432/tcp)"
  DB_PASSWORD="$POSTGRES_PASSWORD" \
    SPRING_DATASOURCE_USERNAME=incident_test \
    SPRING_DATASOURCE_URL="jdbc:postgresql://${test_address}/incident_db" \
    ./mvnw -B clean verify
)
```

## Rotate an existing development database password

1. Confirm the existing named volume is attached and make a protected backup. Stop clients that use the database and start the Compose PostgreSQL service with that same volume.
2. Open an interactive session with `docker compose exec postgres sh -c 'exec psql -X -U "$POSTGRES_USER" -d "$POSTGRES_DB"'`. Confirm the role with `\conninfo`, then run `\password` and enter the new password at the prompts. If the configured role cannot connect, use an already authorized database administrator to rotate the intended role.
3. Update the ignored `.env` and the environment of each client. Restart the clients. Use a new password-authenticated TCP connection through the published port to verify the replacement works and the old credential is rejected. Rotate any reuse separately.

The PostgreSQL image uses `POSTGRES_PASSWORD` when initializing an empty data directory. Keep the existing volume during rotation. [PostgreSQL psql reference](https://www.postgresql.org/docs/17/app-psql.html) · [PostgreSQL Docker image](https://hub.docker.com/_/postgres)
