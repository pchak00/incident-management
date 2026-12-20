#!/usr/bin/env python3
"""Run the release workflow against a project and credentials owned by this process."""
import argparse
import http.cookiejar
import json
import os
from pathlib import Path
import secrets
import socket
import subprocess
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request


def eventually(read, condition, label):
    deadline = time.monotonic() + 45
    while time.monotonic() < deadline:
        value = read()
        if condition(value):
            return value
        time.sleep(0.25)
    raise AssertionError(label)


class Session:
    def __init__(self, origin):
        self.origin = origin
        self.cookies = http.cookiejar.CookieJar()
        self.client = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.cookies))
        self.csrf = {}

    def request(self, path, method="GET", body=None, *, status=200, form=False, csrf=True):
        headers = dict(self.csrf) if method != "GET" and csrf else {}
        if body is not None:
            headers["Content-Type"] = "application/x-www-form-urlencoded" if form else "application/json"
            body = (urllib.parse.urlencode(body) if form else json.dumps(body)).encode()
        request = urllib.request.Request(self.origin + path, body, headers, method=method)
        try:
            response = self.client.open(request, timeout=10)
        except urllib.error.HTTPError as exc:
            response = exc
        with response:
            assert response.status == status, (method, path, response.status, status)
            result = response.read()
            return json.loads(result) if result and "json" in response.headers.get("Content-Type", "") else result

    def login(self, email, password):
        self.token()
        before = self.session_cookie().value
        self.request("/api/auth/login", "POST", dict(email=email, password=password), status=204, form=True)
        cookie = self.session_cookie()
        assert cookie.value != before, "Login must rotate the pre-authentication session"
        assert cookie.has_nonstandard_attr("HttpOnly") and cookie.get_nonstandard_attr("SameSite") == "Lax"
        assert not cookie.secure, "The loopback HTTP overlay must allow its session cookie"
        self.token()

    def session_cookie(self):
        return next(cookie for cookie in self.cookies if cookie.name == "JSESSIONID")

    def token(self):
        body = self.request("/api/auth/csrf")
        self.csrf = {body["headerName"]: body["token"]}


def run(args, directory):
    administrator_email = "admin@void.local" if args.startup_scripts else "maya.patel@example.org"
    administrator_password = secrets.token_urlsafe(32)
    responder_email = "alex.morgan@example.org"
    responder_password = secrets.token_urlsafe(32)
    os.umask(0o077)
    if args.startup_scripts:
        directory = directory / "installation"
    else:
        (directory / "database-password").write_text(secrets.token_urlsafe(32))
        (directory / "administrator-password").write_text(administrator_password)
    with socket.socket() as available:
        available.bind(("127.0.0.1", 0))
        port = str(available.getsockname()[1])
    origin = f"http://127.0.0.1:{port}"
    project = ("void-install-smoke-" if args.startup_scripts else "void-smoke-") + secrets.token_hex(5)
    env = dict(os.environ, VOID_UID=str(os.getuid()), VOID_GID=str(os.getgid()), VOID_PORT=port,
               VOID_SECRETS_DIR=str(directory), VOID_ADMIN_EMAIL=administrator_email, VOID_ADMIN_NAME="Maya Patel")
    private_images = []
    if args.startup_scripts:
        env.pop("VOID_ADMIN_EMAIL")
        env["VOID_PROJECT_NAME"] = project
        env["COMPOSE_REMOVE_ORPHANS"] = "true"  # The scripts must preserve the optional demo.
        for name, image in [("VOID_IMAGE", "void"), ("VOID_POSTGRES_IMAGE", "void-postgres"),
                            ("VOID_DEMO_IMAGE", "void-demo")]:
            env[name] = f"{image}:{project}"
            private_images.append(env[name])
    base = ["docker", "compose", "--env-file", "/dev/null", "-p", project, "-f", "compose.release.yaml"]
    bootstrap = ["-f", "compose.bootstrap.yaml"]
    demo = ["-f", "compose.demo.yaml"]
    up = ("up", "-d", "--wait", "--wait-timeout", "120")
    build = "--no-build" if args.no_build else "--build"

    def compose(overrides, *command, **kwargs):
        return subprocess.run(base + overrides + list(command), env=env, check=True, text=True, **kwargs)

    def script(name, *command, **kwargs):
        return subprocess.run([f"./{name}.sh", *command], env=env, text=True, **kwargs)

    def capture(stage, incident_id):
        if not args.screenshots:
            return
        subprocess.run(["node", "scripts/capture-release.cjs", stage, origin, str(args.screenshots), str(incident_id)],
                       check=True, env=dict(env, VOID_SMOKE_ADMIN_FILE=str(directory / "administrator-password")))

    def database(sql):
        return compose([], "exec", "-T", "postgres", "psql", "-XAtq", "-U", "void", "-d", "void",
                       "-v", "ON_ERROR_STOP=1", "-c", sql, capture_output=True).stdout.strip()

    try:
        if args.startup_scripts:
            # Force an interruption after secrets and the database exist, before the app can bind.
            with socket.socket() as occupied:
                occupied.bind(("127.0.0.1", int(port)))
                occupied.listen()
                interrupted = script("start", capture_output=True)
            assert interrupted.returncode != 0 and "administrator setup did not finish" in interrupted.stderr.lower()
            assert database("select to_regclass('public.authentication_state') is null") == "t"
            administrator_file = directory / "administrator-password"
            database_file = directory / "database-password"
            initial_secrets = (administrator_file.read_bytes(), database_file.read_bytes())
            assert directory.stat().st_mode & 0o777 == 0o700
            assert all(path.stat().st_mode & 0o777 == 0o600 for path in (administrator_file, database_file))
            assert all(secret.strip().decode() not in interrupted.stdout + interrupted.stderr
                       for secret in initial_secrets)
            for _ in range(2):
                started = script("start", check=True, capture_output=True)
                assert origin in started.stdout and administrator_email in started.stdout
                assert "./start.sh --password" in started.stdout
                assert all(secret.strip().decode() not in started.stdout + started.stderr
                           for secret in initial_secrets)
            assert initial_secrets == (administrator_file.read_bytes(), database_file.read_bytes())
            retrieved = script("start", "--password", check=True, capture_output=True)
            administrator_password = administrator_file.read_text().strip()
            assert retrieved.stdout.strip() == administrator_password
            assert database("select bootstrap_completed from authentication_state where id = 1") == "t"
            assert database("select count(*) from authentication_accounts") == "1"
            app_id = compose([], "ps", "-q", "app", capture_output=True).stdout.strip()
            mounts = subprocess.check_output(["docker", "inspect", "-f", "{{json .Mounts}}", app_id], text=True)
            assert not any("administrator_password" in mount["Destination"] for mount in json.loads(mounts))
            print("Startup scripts resumed incomplete setup, preserved secrets, and removed the bootstrap mount.", flush=True)
        else:
            compose(bootstrap, *up, build)
        anonymous = Session(origin)
        assert b"/void/js/app.js" in anonymous.request("/")
        assert anonymous.request("/actuator/health")["status"] == "UP"
        anonymous.request("/api/services", status=401)
        anonymous.request("/api/auth/login", "POST", dict(email=administrator_email, password=administrator_password),
                          status=403, form=True, csrf=False)
        admin = Session(origin)
        admin.login(administrator_email, administrator_password)
        administrator = admin.request("/api/auth/me")
        assert administrator["roles"] == ["ADMIN"]
        assert admin.request("/api/monitoring/status") == {"enabled": False}
        assert database("select string_agg(version, ',' order by installed_rank) from flyway_schema_history where success") == "1,2,3,4,5,6"
        assert compose([], "exec", "-T", "app", "id", "-u", capture_output=True).stdout.strip() != "0"
        assert compose([], "port", "app", "8080", capture_output=True).stdout.strip() == f"127.0.0.1:{port}"
        postgres_id = compose([], "ps", "-q", "postgres", capture_output=True).stdout.strip()
        bindings = subprocess.check_output(["docker", "inspect", "--format",
                                            "{{json .HostConfig.PortBindings}}", postgres_id], text=True)
        assert not json.loads(bindings)
        print("Fresh Flyway V1–V6, protected bootstrap, loopback port, private database, non-root app, CSRF and anonymous denial verified.", flush=True)

        # Recreate the app without the bootstrap override before enabling the controlled monitor.
        if args.startup_scripts:
            script("demo", "enable", check=True)
        else:
            compose(demo, *up, build)
        admin = Session(origin)
        admin.login(administrator_email, administrator_password)
        assert admin.request("/api/monitoring/status") == {"enabled": True}
        engineer = admin.request("/api/engineers", "POST", {
            "engineerName": "Alex Morgan", "engineerPosition": "Site reliability engineer", "email": responder_email,
        }, status=201)
        engineer_path = f"/api/engineers/{engineer['id']}"
        admin.request(engineer_path + "/roles", "PUT", {"roles": ["RESPONDER"]})
        admin.request(engineer_path + "/account", "POST", {"password": responder_password}, status=201)

        service = admin.request("/api/services", "POST", {
            "serviceName": "Product Catalog API", "serviceUrl": "http://catalog.demo.test:8080/health",
            "checkIntervalSeconds": 2,
        }, status=201)
        service_path = f"/api/services/{service['id']}"
        eventually(lambda: admin.request(service_path), lambda s: s["status"] == "HEALTHY", "Initial health check")
        if args.startup_scripts:
            script("demo", "outage", check=True)
        else:
            compose(demo, "exec", "-T", "demo", "touch", "/tmp/void-demo-outage")
        failure = eventually(lambda: admin.request(service_path), lambda s: s["status"] == "UNHEALTHY", "Outage threshold")
        assert failure["consecutiveFailures"] >= 3
        incidents = eventually(lambda: admin.request("/api/incidents?unresolvedOnly=true"),
                               lambda page: page["totalElements"] == 1, "One open incident")
        incident = incidents["items"][0]
        assert incident["status"] == "OPEN"
        incident_path = f"/api/incidents/{incident['id']}"
        capture("outage", incident["id"])
        responder = Session(origin)
        responder.login(responder_email, responder_password)
        responder.request(incident_path + "/acknowledge", "POST")
        responder.request(incident_path + "/assign", "POST", {"assigneeId": engineer["id"]}, status=403)
        admin.request(incident_path + "/assign", "POST", {"assigneeId": engineer["id"]})
        if args.startup_scripts:
            script("demo", "recover", check=True)
        else:
            compose(demo, "exec", "-T", "demo", "rm", "-f", "/tmp/void-demo-outage")
        recovered = eventually(lambda: admin.request(incident_path),
                               lambda item: item["service"]["healthStatus"] == "HEALTHY", "Service recovery")
        assert recovered["status"] == "WORKING"
        events = admin.request(incident_path + "/events")["items"]
        assert [event["type"] for event in events] == ["CREATED", "ACKNOWLEDGED", "LEAD_ASSIGNED", "SERVICE_RECOVERED"]
        assert events[2]["actor"]["id"] == administrator["id"] and events[3]["origin"] == "SYSTEM"
        capture("recovered", incident["id"])
        assert responder.request(incident_path + "/resolve", "POST")["status"] == "RESOLVED"
        content = (
            "Impact: The catalog health endpoint returned HTTP 503 during a controlled availability drill. "
            "Three consecutive failures opened this incident.\n\n"
            "Response: Alex Morgan acknowledged the alert and took lead ownership. The operator restored HTTP 200 "
            "and monitoring recorded recovery. Alex verified the recovered state before resolving manually.\n\n"
            "Follow-up: Repeat the drill after changing monitoring intervals to verify alert timing."
        )
        responder.request(incident_path + "/report", "POST", {"content": content}, status=201)
        print("Observed HEALTHY, three consecutive failures, one incident, acknowledgement, assignment, recovery, manual resolution and report creation.", flush=True)

        if args.startup_scripts:
            updated_password = secrets.token_urlsafe(32)
            admin.request("/api/auth/change-password", "POST", {
                "currentPassword": administrator_password, "newPassword": updated_password,
            }, status=204)
            script("stop", check=True)
            assert not compose(demo, "ps", "-q", capture_output=True).stdout.strip()
            backup = database_file.with_name("held-database-password")
            database_file.rename(backup)
            try:
                missing = script("start", capture_output=True)
                assert missing.returncode != 0 and "restore its original database-password" in missing.stderr.lower()
                assert not database_file.exists()
            finally:
                backup.rename(database_file)
            script("start", check=True)
            assert initial_secrets == (administrator_file.read_bytes(), database_file.read_bytes())
            admin = Session(origin)
            admin.token()
            admin.request("/api/auth/login", "POST", dict(email=administrator_email, password=administrator_password),
                          status=401, form=True)
            admin.login(administrator_email, updated_password)
            assert admin.request("/api/monitoring/status") == {"enabled": True}
            print("Restart preserved the changed administrator password and refused to replace a missing database secret.", flush=True)
        else:
            compose(demo, "stop")
            compose(demo, *up, "--no-build")
            admin = Session(origin)
            admin.login(administrator_email, administrator_password)
        report = admin.request(incident_path + "/report")
        assert report["content"] == content and report["author"]["id"] == engineer["id"]
        assert admin.request(incident_path)["status"] == "RESOLVED"
        assert database("select count(*) from authentication_accounts") == "2"
        capture("report", incident["id"])
        print("Graceful stop and ordinary restart preserved administrator, engineer, incident and report.", flush=True)
    finally:
        # Only the randomly named project created above is eligible for teardown.
        compose(demo, "down", "--volumes")
        if private_images:
            subprocess.run(["docker", "image", "rm", *private_images], check=False,
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--no-build", action="store_true", help="reuse an already built VOID_IMAGE")
    modes.add_argument("--startup-scripts", action="store_true", help="exercise start.sh, stop.sh and demo.sh with fresh images")
    parser.add_argument("--screenshots", type=Path, help="capture Chromium views with PLAYWRIGHT_MODULE")
    arguments = parser.parse_args()
    if arguments.startup_scripts and arguments.screenshots:
        parser.error("use the manual Compose workflow to capture screenshots")
    with tempfile.TemporaryDirectory(prefix="void-release-") as secrets_dir:
        run(arguments, Path(secrets_dir))
