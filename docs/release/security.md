# Release security and credential remediation

## Verified local boundary

The release stack publishes only the app and binds its host port to IPv4 loopback. PostgreSQL and the optional demo have no host-published ports. The app runs without elevated Linux capabilities on a read-only root filesystem with a writable temporary directory. Its image excludes secret files, test tooling, reference material, and Git history. The first-run overlay mounts a protected administrator secret, and ordinary startup omits that mount. The PostgreSQL password remains a separate file mounted into the two services that use it. Docker daemon and host users with access to the secret files remain trusted operators.

A locally run Compose smoke test verified CSRF rejection, anonymous access denial, role checks, session rotation on login, and persistence across stop and restart. The application keeps Secure cookies as its default. Only explicit local HTTP configurations allow the loopback browser to use a session without TLS. Monitoring remains opt-in and subject to the existing operator allowlist, address checks, redirect denial and request deadline.

The local release uses a dedicated PostgreSQL cluster with an owner account for Flyway, server-side sessions, and a single scheduler. Any public deployment needs a separately reviewed topology with TLS, Secure cookies, a validated ingress origin, least-privilege database credentials, and egress controls. Use external login rate limits with bounded per-client and normalized-account buckets, generic authentication failures, and a shared global ceiling. Validate the source address at the trusted ingress before using it for throttling and confirm rejected attempts produce consistent responses. Keep the current stack on loopback. [OWASP authentication guidance](https://cheatsheetseries.owasp.org/cheatsheets/Authentication_Cheat_Sheet.html#login-throttling) · [Docker port publishing](https://docs.docker.com/engine/network/port-publishing/)

## Dependency assessment

OSV-Scanner 2.8.0 flagged baseline Tomcat 11.0.24, Jackson 3.1.5, and Alpine runtime packages. Spring Boot 4.1.4 supplies Tomcat 11.0.30 and Jackson 3.1.9. The rebuilt app image also takes the fixes in the Alpine 3.24 repositories. After rebuilding, the scanner reported zero matches across 160 resolved Maven SBOM entries and zero across 167 entries in the application image. The initial companion scans also flagged upstream Debian packages, the PostgreSQL image’s bundled Go privilege helper, and the demo Nginx image. The release builds PostgreSQL 17 on patched Alpine and uses the distro `su-exec` helper for the upstream entrypoint’s existing user transition. The demo installs Nginx 1.30.9 from Alpine. The rebuilt PostgreSQL image had zero matches across 46 entries. The rebuilt demo image had zero matches across 18 entries. These checks describe the advisory data and artifacts scanned at verification time. [Spring Boot 4.1.4 release](https://github.com/spring-projects/spring-boot/releases/tag/v4.1.4) · [OSV-Scanner](https://google.github.io/osv-scanner/)

Reproduce the Maven and application image scans with OSV-Scanner installed. The companion tags built by Compose are `void-postgres:17` and `void-demo:local`.

```bash
./mvnw -B -ntp org.cyclonedx:cyclonedx-maven-plugin:2.9.1:makeBom \
  -DoutputFormat=json -DincludeTestScope=true
osv-scanner scan source -L target/bom.json --all-packages
docker build -t void:local .
osv-scanner scan image --all-packages void:local
```

## Redacted historical assessment

A Git object scan found two distinct historical database credential values across three paths. The counts are revisions containing assignments, not distinct credentials. Both the local branch and the locally recorded remote-tracking branch contain the affected history.

| Path | Reachable revisions containing the values |
|---|---:|
| `.env` | 2 |
| `credentials.env` | 17 |
| `src/main/resources/application.properties` | 1 |

Neither value matched the current tracked tree. The current scan also checked private-key markers and common GitHub token prefixes. The assessment covered locally available refs. Forks, other clones, and cached remote views require separate investigation. No credentials or secret fingerprints are included here.

### Proposed procedure, subject to owner approval

1. Inventory all uses of the exposed database roles and any credentials reused elsewhere. Make a protected backup and test restoration. Rotate or revoke each affected credential at its source, then update protected deploy configuration and verify old credentials fail. For a PostgreSQL volume already initialized, edit the actual role password with `psql \password` and coordinate the application restart. [Existing-volume rotation steps](../development.md#rotate-an-existing-development-database-password)
2. Decide whether rotation is sufficient for publication or whether a history purge is required. For a purge, freeze collaboration and take an encrypted, access-restricted backup. Rehearse `git-filter-repo --sensitive-data-removal` in a disposable clone. Remove the two historical environment-file paths and use a protected replacement file for the embedded value in application configuration, preserving the source file.
3. Scan all rewritten refs, check the intended source tree and tests, then obtain separate approval for remote history changes. Coordinate clean clones, fork remediation, protected branches, releases and cached pull-request references with the owner and GitHub Support as applicable. Enable push protection and secret scanning before subsequent publication. [GitHub sensitive-data removal guidance](https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/removing-sensitive-data-from-a-repository)
