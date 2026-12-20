// Run after packaging with PLAYWRIGHT_MODULE pointing to a Playwright installation.
const { chromium } = require(process.env.PLAYWRIGHT_MODULE || "playwright");
const assert = require("node:assert/strict");
const { execFileSync, spawn } = require("node:child_process");
const { randomUUID } = require("node:crypto");
const { createServer } = require("node:http");
const { mkdtemp, mkdir, open, readFile, rm } = require("node:fs/promises");
const { tmpdir } = require("node:os");
const { resolve, join } = require("node:path");
const { setTimeout: wait } = require("node:timers/promises");

const jar = resolve(process.argv[2] || "target/incident-management-0.0.1-SNAPSHOT.jar");
const screenshots = resolve(process.argv[3] || "docs/design/verification");
const database = `void-browser-${randomUUID().slice(0, 8)}`;
const adminPassword = randomUUID();
const firstPassword = randomUUID();
const secondPassword = randomUUID();
const credentials = { ...process.env, POSTGRES_PASSWORD: randomUUID() };
const docker = (...args) => execFileSync("docker", args, { env: credentials, encoding: "utf8" }).trim();

async function eventually(action, description, timeout = 45000) {
  const deadline = Date.now() + timeout;
  do {
    if (await action()) return;
    await wait(200);
  } while (Date.now() < deadline);
  throw new Error(description);
}

async function login(page, email, password) {
  await page.getByRole("textbox", { name: "Email" }).fill(email);
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await page.getByRole("navigation", { name: "Preferences" }).waitFor();
}

async function submit(page, name) {
  const dialog = page.getByRole("dialog");
  await dialog.getByRole("button", { name, exact: true }).click();
  try {
    await dialog.waitFor({ state: "hidden", timeout: 10000 });
  } catch {
    throw new Error(`${name}: ${await dialog.getByRole("alert").textContent()}`);
  }
}

async function assertNoAbsentText(page) {
  const text = await page.locator("main").innerText();
  assert.doesNotMatch(text, /(?:^|\n)\s*(?:null|undefined)\s*(?:\n|$)/);
}

async function dashboard() {
  const directory = await mkdtemp(join(tmpdir(), "void-browser-"));
  let healthy = true;
  const endpoint = createServer((request, response) => {
    response.writeHead(healthy ? 200 : 503);
    response.end();
  });
  let processApp;
  let browser;
  let databaseStarted = false;
  try {
    await mkdir(screenshots, { recursive: true });
    await new Promise(resolve => endpoint.listen(0, "127.0.0.1", resolve));
    const url = `http://127.0.0.1:${endpoint.address().port}/health`;
    docker("run", "--detach", "--rm", "--name", database, "--tmpfs", "/var/lib/postgresql/data",
      "--publish", "127.0.0.1::5432", "--env", "POSTGRES_PASSWORD", "--env", "POSTGRES_USER=runtime",
      "--env", "POSTGRES_DB=incident_db", "--env", "PGDATA=/var/lib/postgresql/data/pgdata", "postgres:17");
    databaseStarted = true;
    const address = docker("port", database, "5432/tcp");
    await eventually(() => {
      try {
        docker("exec", database, "pg_isready", "-q", "-h", "127.0.0.1", "-U", "runtime", "-d", "incident_db");
        return true;
      } catch {
        return false;
      }
    }, "Disposable PostgreSQL did not start.");
    const secret = join(directory, "bootstrap-password");
    const secretFile = await open(secret, "wx", 0o600);
    await secretFile.writeFile(adminPassword);
    await secretFile.close();
    const logfile = join(directory, "app.log");
    const log = await open(logfile, "w");
    processApp = spawn("java", ["-jar", jar, "--server.port=0", "--spring.profiles.active=local-management",
      "--incident.bootstrap.enabled=true", "--incident.bootstrap.email=operator@example.org",
      "--incident.bootstrap.name=Operator", "--incident.bootstrap.position=Administrator",
      `--incident.bootstrap.password-file=${secret}`, "--incident.monitoring.enabled=true",
      "--incident.monitoring.poll-delay=100ms", `--incident.monitoring.trusted-internal-endpoints[0]=${url}`],
    { env: { ...process.env, DB_PASSWORD: credentials.POSTGRES_PASSWORD,
      SPRING_DATASOURCE_USERNAME: "runtime", SPRING_DATASOURCE_URL: `jdbc:postgresql://${address}/incident_db` },
    stdio: ["ignore", log.fd, log.fd] });
    await log.close();
    let origin;
    await eventually(async () => {
      const log = await readFile(logfile, "utf8");
      const port = /Tomcat started on port (\d+)/.exec(log)?.[1];
      if (processApp.exitCode !== null) throw new Error("Packaged application exited during startup.");
      if (port && log.includes("Started IncidentManagementApplication")) origin = `http://127.0.0.1:${port}`;
      return origin;
    }, "Packaged application did not start.");

    browser = await chromium.launch();
    const viewport = { width: 1440, height: 900 };
    const admin = await browser.newPage({ viewport, reducedMotion: "reduce" });
    const responder = await browser.newPage({ viewport });
    const secondSession = await browser.newPage({ viewport });
    const errors = [];
    for (const page of [admin, responder, secondSession]) {
      page.on("pageerror", error => errors.push(error.message));
      page.on("console", message => {
        if (/Content Security Policy/i.test(message.text())) errors.push(message.text());
      });
      page.setDefaultTimeout(20000);
    }
    const go = (page, route = "") => page.goto(`${origin}/${route ? `#${route}` : ""}`);
    const shot = async (page, name) => {
      await page.mouse.move(0, 0);
      await page.evaluate(() => document.fonts.ready);
      await page.screenshot({ path: join(screenshots, `${name}.png`) });
    };
    const theme = page => page.getByRole("button", { name: "Appearance (light theme)" });
    await go(admin);
    await admin.getByRole("heading", { name: "Sign in" }).waitFor();
    await shot(admin, "login-dark");
    await theme(admin).click();
    await admin.reload();
    await admin.getByRole("heading", { name: "Sign in" }).waitFor();
    assert.equal(await admin.locator("html").getAttribute("data-theme"), "light");
    await shot(admin, "login-light");
    await theme(admin).click();

    await login(admin, "operator@example.org", adminPassword);
    const textNodes = await admin.evaluate(async () => {
      const { el, replace } = await import("/void/js/ui.js");
      const target = el("div", {}, [null, undefined, 0]);
      const initial = target.textContent;
      replace(target, null, [undefined, "", 0, false, el("span", {}, "null and undefined")]);
      return [initial, ...Array.from(target.childNodes, child => child.textContent)];
    });
    assert.deepEqual(textNodes, ["0", "", "0", "false", "null and undefined"]);
    for (const [title, label] of [["Services", "services"], ["Incidents", "incidents"]]) {
      await admin.getByRole("link", { name: title, exact: true }).click();
      await admin.getByText(`No ${label} match these filters.`, { exact: true }).waitFor();
      await assertNoAbsentText(admin);
    }
    await admin.getByRole("link", { name: "Engineers", exact: true }).click();
    await admin.getByRole("button", { name: "+ New engineer", exact: true }).click();
    await admin.getByRole("dialog").getByLabel("Name").fill("Alex Morgan");
    await admin.getByRole("dialog").getByLabel("Position").fill("On-call engineer");
    await admin.getByRole("dialog").getByLabel("Email").fill("responder@example.org");
    await submit(admin, "Register engineer");
    await admin.getByRole("button", { name: "Provision account for Alex Morgan" }).click();
    await admin.getByRole("dialog").getByLabel("New password").fill(firstPassword);
    await submit(admin, "Provision account");

    await go(secondSession, "services");
    await login(secondSession, "responder@example.org", firstPassword);
    await secondSession.getByRole("heading", { name: "Account" }).waitFor();
    assert.equal(await secondSession.getByRole("link", { name: "Services" }).count(), 0);
    await admin.getByRole("button", { name: "Manage roles for Alex Morgan" }).click();
    await admin.getByRole("dialog").getByLabel("Responder", { exact: true }).check();
    await submit(admin, "Save roles");

    await admin.getByRole("button", { name: "Manage roles for Operator" }).click();
    await admin.getByRole("dialog").getByLabel("Administrator", { exact: true }).uncheck();
    await admin.getByRole("dialog").getByRole("button", { name: "Save roles" }).click();
    await admin.getByRole("dialog").getByText(/At least one administrator with an authentication account is required/i).waitFor();
    await admin.getByRole("dialog").getByRole("button", { name: "Cancel" }).click();

    await admin.getByRole("link", { name: "Services", exact: true }).click();
    await admin.getByRole("button", { name: "+ New service", exact: true }).click();
    await admin.getByLabel("Service name").fill("Payment API");
    await admin.getByLabel("Endpoint URL").fill(url);
    await admin.getByLabel("Check interval (seconds)").fill("1");
    await submit(admin, "Register service");
    await admin.getByRole("cell", { name: "Healthy", exact: true }).waitFor();
    await admin.getByRole("button", { name: "Failing", exact: true }).click();
    await admin.getByText("No services match these filters.", { exact: true }).waitFor();
    await assertNoAbsentText(admin);
    await admin.getByRole("button", { name: "All", exact: true }).click();
    await admin.getByText("1–1 of 1 services", { exact: true }).waitFor();
    assert.equal(await admin.getByRole("navigation", { name: "services pagination" }).count(), 0);
    for (const name of ["Identity service", "Orders API", "Notifications", "Storage"]) {
      await admin.getByRole("button", { name: "+ New service", exact: true }).click();
      await admin.getByLabel("Service name").fill(name);
      await admin.getByLabel("Endpoint URL").fill(url);
      await submit(admin, "Register service");
    }
    healthy = false;

    await go(responder, "incidents");
    await login(responder, "responder@example.org", firstPassword);
    const incident = responder.getByRole("link", { name: /Payment API/ });
    await incident.waitFor();
    await admin.getByRole("cell", { name: "Unhealthy", exact: true }).first().waitFor();
    await admin.reload();
    await admin.getByRole("cell", { name: "Unhealthy", exact: true }).first().waitFor();
    await shot(admin, "services-dark");
    await admin.getByRole("link", { name: "Overview", exact: true }).click();
    await admin.getByRole("heading", { name: "Active incidents" }).waitFor();
    await shot(admin, "overview-dark");
    await theme(admin).click();
    await shot(admin, "overview-light");
    await theme(admin).click();

    await admin.setViewportSize({ width: 390, height: 844 });
    await admin.getByRole("button", { name: "Menu", exact: true }).click();
    await admin.getByRole("link", { name: "Services", exact: true }).waitFor();
    await admin.getByRole("link", { name: "Services", exact: true }).press("Escape");
    assert.equal(await admin.getByRole("button", { name: "Menu" }).getAttribute("aria-expanded"), "false");
    assert.equal(await admin.evaluate(() => document.documentElement.scrollWidth), 390);
    await shot(admin, "overview-mobile-dark");
    await admin.setViewportSize({ width: 820, height: 900 });
    assert.equal(await admin.evaluate(() => document.documentElement.scrollWidth), 820);
    await admin.setViewportSize(viewport);

    const route = (await incident.getAttribute("href")).slice(1);
    await incident.click();
    await responder.getByText("Incident created", { exact: true }).first().waitFor();
    await assertNoAbsentText(responder);
    await responder.getByRole("button", { name: "Acknowledge incident" }).click();
    await submit(responder, "Acknowledge incident");
    await responder.getByText("Incident acknowledged", { exact: true }).waitFor();
    assert.equal(await responder.getByRole("button", { name: "Assign lead" }).count(), 0);

    await go(admin, route);
    await admin.getByRole("button", { name: "Assign lead" }).click();
    await admin.getByRole("option", { name: /Alex Morgan/ }).waitFor({ state: "attached" });
    await admin.getByLabel("Lead engineer", { exact: true }).selectOption({ label: "Alex Morgan · responder@example.org" });
    await submit(admin, "Assign lead");
    await admin.getByText("Operator · Alex Morgan assigned as incident lead", { exact: true }).waitFor();
    healthy = true;
    await admin.getByText("Service is healthy. Incident remains unresolved.", { exact: true }).waitFor();
    await admin.getByText("Service recovered", { exact: true }).waitFor();
    await admin.reload();
    await admin.getByText("Service recovered", { exact: true }).waitFor();
    await shot(admin, "incident-dark");

    const resolve = responder.getByRole("button", { name: "Resolve incident", exact: true });
    await resolve.waitFor();
    await resolve.click();
    await submit(responder, "Resolve incident");
    await responder.getByText("Incident resolved", { exact: true }).last().waitFor();
    await assertNoAbsentText(responder);
    await responder.getByRole("button", { name: "+ Write report" }).click();
    await responder.getByRole("dialog").getByRole("textbox", { name: /^Report/ }).fill("Recovered after dependency restart.");
    await submit(responder, "Publish report");
    await responder.getByRole("button", { name: "Edit report" }).click();
    const report = responder.getByRole("dialog").getByRole("textbox", { name: /^Report/ });
    await report.fill("Updated findings. <b>Plain text.</b>");
    await responder.waitForResponse(response => response.request().method() === "GET"
      && /\/api\/incidents\/\d+\/report$/.test(response.url()) && response.ok());
    assert.equal(await report.inputValue(), "Updated findings. <b>Plain text.</b>");
    await submit(responder, "Save report");
    await responder.getByText("Updated findings. <b>Plain text.</b>", { exact: true }).waitFor();
    assert.equal(await responder.locator(".report-content b").count(), 0);
    await admin.reload();
    await admin.getByText("Updated findings. <b>Plain text.</b>", { exact: true }).waitFor();
    assert.equal(await admin.getByRole("button", { name: "Edit report" }).count(), 0);

    await responder.getByRole("link", { name: "Services", exact: true }).click();
    await responder.getByRole("table", { name: "Services" }).waitFor();
    assert.equal(await responder.getByRole("button", { name: "+ New service" }).count(), 0);
    await responder.getByRole("link", { name: "Account", exact: true }).click();
    await responder.getByLabel("Current password").fill(firstPassword);
    await responder.getByLabel("New password").fill(secondPassword);
    await responder.getByRole("button", { name: "Change password" }).click();
    await responder.getByText("Password changed. Sign in again.").waitFor();
    await secondSession.reload();
    await secondSession.getByRole("heading", { name: "Sign in" }).waitFor();
    assert.equal((await secondSession.request.get(`${origin}/api/auth/me`)).status(), 401);
    await login(responder, "responder@example.org", secondPassword);
    await responder.locator("aside").getByRole("button", { name: "Sign out" }).click();
    await responder.getByRole("heading", { name: "Sign in" }).waitFor();
    const me = await responder.request.get(`${origin}/api/auth/me`);
    assert.equal(me.status(), 401);
    assert.deepEqual(errors, []);
    console.log("Packaged Chromium workflow passed. Captured seven screens. No page or CSP errors.");
  } finally {
    await browser?.close();
    if (processApp && processApp.exitCode === null) {
      processApp.kill();
      await new Promise(resolve => processApp.once("exit", resolve));
    }
    endpoint.close();
    if (databaseStarted) docker("stop", database);
    await rm(directory, { recursive: true, force: true });
  }
}

dashboard().catch(error => { console.error(error.message); process.exitCode = 1; });
