# Phase 7.1 local release verification

Verified on Docker Engine 29.10.2 and Compose 5.8.1. The application image uses digest-pinned Eclipse Temurin 21 JDK and JRE Alpine bases. The verified Java runtime is Temurin 21.0.13.1 with Alpine 3.24.4. The Maven Wrapper is 3.3.4 and installs Maven 3.9.16. Build-time Alpine updates keep the runtime packages patched. Two independent application builds produced the same JAR checksum. Rebuilding later can select newer Alpine packages even when the base-image digest is unchanged.

| Check | Local result |
|---|---|
| Clean Maven verification | 104 passed, 0 failures, 0 errors, 0 skipped. Host JDK 21.0.11 and Testcontainers PostgreSQL 17.11. |
| OCI artifact | Multi-stage executable JAR with frontend assets. Runtime defaults to UID/GID 10001 and the local Compose stack uses the operator UID/GID for protected file mounts. |
| Fresh Compose deployment | PostgreSQL 17.12 on Alpine, Flyway V1–V6, both health checks green. The preview already occupied port 8081, so verification used separate project names and isolated ports. |
| Authentication | Protected first bootstrap, anonymous API rejection, CSRF validation, session ID rotation, and HttpOnly/SameSite=Lax on the local HTTP session. Ordinary startup succeeded after removing the bootstrap overlay. |
| Incident workflow | Product Catalog API became Healthy. Three 503 responses opened one incident. A responder acknowledged it, an administrator assigned the lead, and recovery appeared while the incident remained Working. The lead resolved it and authored a report. |
| Persistence | Stopping and restarting both containers preserved the provisioned accounts, resolved incident, report content, and authorship. Graceful application shutdown was observed in the container logs. |
| Browser | Chromium rendered authenticated desktop views and the mobile incident page from the Compose stack. The mobile check confirmed an overflow-free 390px viewport. The [earlier Chromium and Firefox dashboard suite](../design/verification/README.md) also remains reproducible. |
| OpenAPI | Redocly minimal rules passed with zero warnings. All 28 method/path pairs matched the MVC controllers, authentication filters, and Actuator health. |
| CI | The workflow passed local actionlint. Its Maven, image build, and Compose commands were executed locally. Hosted Maven, image build, and persistent Compose verification passed on the exact [v1.0.0 release commit](https://github.com/pchak00/incident-management/actions/runs/50584336399). |

## JaCoCo coverage

The Maven agent instruments the normal Surefire JVM for both unit and Spring/Testcontainers integration tests. There are no coverage exclusions or thresholds. The repository package contains Spring Data interfaces without executable coverage counters.

| Package | Lines | Branches |
|---|---:|---:|
| **Overall** | **92.51% (1,235/1,335)** | **67.30% (463/688)** |
| Domain entities | 98.18% | 66.38% |
| Management application services | 95.79% | 79.17% |
| Incident application services | 99.16% | 88.46% |
| Monitoring application services | 97.83% | 100.00% |
| Authentication application services | 98.63% | 84.78% |
| REST API | 95.21% | 80.00% |
| Monitoring infrastructure | 80.14% | 56.44% |
| Security infrastructure | 87.95% | 58.33% |

## Reproduce the Compose and browser verification

```bash
./mvnw -B -ntp clean verify
python3 scripts/smoke-compose.py --startup-scripts
```

The startup-script workflow creates an isolated Compose project, port, secrets directory, volume, and image tags, then removes its own disposable resources. It tests a port conflict and recovery, repeated startup, credential preservation, and persistence through restart. Run the script without `--startup-scripts` to exercise the manual Compose workflow. In manual mode, `--no-build` reuses previously built app, PostgreSQL and demo images, and `VOID_IMAGE` selects the app tag. Add `--screenshots /tmp/void-release-screenshots` in manual mode to include Chromium captures using a Playwright install identified by `PLAYWRIGHT_MODULE`. The [host development guide](../development.md#verify-in-chromium-and-firefox) covers installing the browser tooling.

[Overview](screenshots/overview.png) · [Services](screenshots/services.png) · [Recovery](screenshots/recovery.png) · [Report](screenshots/report.png) · [Mobile](screenshots/incident-mobile.png)
