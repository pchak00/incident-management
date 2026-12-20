# Local deployment

Use the [quick start](../README.md#quick-start) to run void. from a clone. The scripts use the same Docker Compose configuration as the manual setup and keep PostgreSQL on a private network.

## Requirements and settings

The scripts target Linux and require Bash 4+, GNU coreutils, `flock` from util-linux, OpenSSL, Docker Engine 28+, and the Docker Compose plugin with `up --wait-timeout` support. Use a regular user with access to the Docker daemon. The scripts are verified on native Linux. For Windows, use a Linux shell and filesystem under WSL2 with a working Docker daemon. Native macOS and Windows shells are outside the verified script configuration.

| Setting | Default | Purpose |
|---|---|---|
| `VOID_PORT` | `8081` | Dashboard port on `127.0.0.1`. Reuse the port when starting again. |
| `VOID_ADMIN_EMAIL` | `admin@void.local` | Email for the initial administrator. Set this before first startup. |
| `VOID_PROJECT_NAME` | `void-install` | Compose project and volume namespace. An additional installation may use a name beginning with `void-install-`. |
| `VOID_SECRETS_DIR` | `${XDG_CONFIG_HOME:-$HOME/.config}/$VOID_PROJECT_NAME` | Protected directory outside the checkout. Use an absolute path owned by your user. |

Use the same project and secrets directory for `./start.sh`, `./start.sh --password`, `./stop.sh`, and the demo commands. Keep the database volume and its password together. Run `./start.sh --build` after pulling source updates to rebuild the container images. Startup can take a few minutes when images need to build.

## First run and recovery

Startup derives the host UID and GID. It creates the secrets directory with mode `0700` and generates separate database and initial administrator passwords in files with mode `0600`. It checks PostgreSQL to determine whether the administrator setup is pending or complete. After bootstrap commits, startup recreates the application without the bootstrap overlay or its administrator password mount.

For deliberate password retrieval, use `./start.sh --password` from a private terminal. Transfer the password to your password manager. The file stores the initial password, so use your changed password from then on. You may remove the initial administrator password file after successful setup and recovery verification. Ordinary startup still requires the **database** password file.

| Symptom | What to do |
|---|---|
| Docker is unavailable | Start the daemon, verify `docker info` succeeds as your user, and rerun startup. |
| Port 8081 is taken | Use `VOID_PORT=8082 ./start.sh` or another free port and open the printed URL. |
| Startup was interrupted | Rerun `./start.sh` with the same project and secrets. It resumes pending setup or switches to ordinary startup if bootstrap already committed. |
| The database volume exists but the password file is missing | Restore the existing database password file from protected storage. Generating a fresh file cannot change the password of an existing PostgreSQL role. |
| Secrets are refused | Check directory ownership and mode `0700`. Secret files must be regular files owned by your user with mode `0600` or `0400`. |
| The application or database fails its health check | Review the Compose output. Use the matching project and Compose files to inspect `logs app postgres`. Preserve the volume and secrets while troubleshooting. |

`./stop.sh` stops the selected installation, including its demo service if enabled. It leaves its containers, volume, and secrets available for restart. Script-managed projects use a separate namespace from the host development and manual release stacks.

## Controlled outage demo

Start the demo with `./demo.sh enable`. It adds the existing demo service and enables monitoring for the exact internal endpoint `http://catalog.demo.test:8080/health`. The demo publishes no host port. Register the endpoint in the dashboard and wait for a successful check before changing its response.

Use `./demo.sh outage` to switch the demo endpoint to HTTP 503 and `./demo.sh recover` to restore HTTP 200. The outage flag lives in the demo container's temporary filesystem and resets when that container restarts. The service settings, incidents, events, and reports persist in PostgreSQL. Starting a project whose demo container already exists also starts the demo.

## Manual Docker Compose setup

Use a separate project, such as `void-manual`, for manual deployments. Choose a protected secrets path outside the checkout and a unique administrator email. Choose a different host port if the script-managed stack is already running.

```bash
export VOID_UID="$(id -u)" VOID_GID="$(id -g)"
export VOID_PORT=8082
export VOID_SECRETS_DIR="${XDG_CONFIG_HOME:-$HOME/.config}/void-manual"
export VOID_ADMIN_EMAIL=operator@example.org
install -d -m 700 "$VOID_SECRETS_DIR"
(umask 077; set -C
 openssl rand -hex 32 > "$VOID_SECRETS_DIR/database-password" &&
 openssl rand -hex 24 > "$VOID_SECRETS_DIR/administrator-password")
docker compose --env-file /dev/null -p void-manual \
  -f compose.release.yaml -f compose.bootstrap.yaml up -d --build --wait
```

The password-generation commands are for first setup. Keep existing secrets with their database and do not repeat them for an existing volume. The application runs with your non-root UID and GID and reads those files through read-only secret mounts. [Docker Compose secret permissions](https://docs.docker.com/reference/compose-file/services/#secrets)

Sign in at `http://127.0.0.1:8082` with the configured email and the initial password from the protected file. Once sign-in succeeds, recreate the app without the bootstrap overlay.

```bash
docker compose --env-file /dev/null -p void-manual -f compose.release.yaml up -d --wait
```

Ordinary startup uses the project-scoped PostgreSQL volume and a private database network. The app listens inside its container and Docker publishes it on host loopback. The loopback Compose configuration permits a local HTTP session cookie. The application defaults to Secure cookies in other configurations. [Docker port publishing](https://docs.docker.com/engine/network/port-publishing/)

For a manual demo, add `-f compose.demo.yaml` to the ordinary startup command and use `--build` if the demo image is missing. Use the same project and Compose files to toggle the internal endpoint.

```bash
docker compose --env-file /dev/null -p void-manual \
  -f compose.release.yaml -f compose.demo.yaml exec -T demo touch /tmp/void-demo-outage

docker compose --env-file /dev/null -p void-manual \
  -f compose.release.yaml -f compose.demo.yaml exec -T demo rm -f /tmp/void-demo-outage
```

For shutdown or restart, use `stop` or `up -d --wait` with the same project and files. Include the demo overlay if enabled. Keep the volume and protected database password together. For host development, existing database adoption, and password rotation, see the [developer reference](development.md).
