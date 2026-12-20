// Invoked by smoke-compose.py against its isolated Compose instance.
const { chromium } = require(process.env.PLAYWRIGHT_MODULE || "playwright");
const assert = require("node:assert/strict");
const { mkdir, readFile } = require("node:fs/promises");
const { join } = require("node:path");

async function capture() {
  const [stage, origin, output, incidentId] = process.argv.slice(2);
  await mkdir(output, { recursive: true });
  const browser = await chromium.launch();
  try {
    const page = await browser.newPage({ viewport: { width: 1440, height: 900 }, reducedMotion: "reduce" });
    const errors = [];
    page.on("pageerror", error => errors.push(error.message));
    await page.goto(origin);
    await page.getByLabel("Email").fill(process.env.VOID_ADMIN_EMAIL);
    await page.getByLabel("Password", { exact: true }).fill((await readFile(process.env.VOID_SMOKE_ADMIN_FILE, "utf8")).trim());
    await page.getByRole("button", { name: "Sign in", exact: true }).click();
    const shot = async filename => {
      await page.evaluate(() => document.fonts.ready);
      await page.mouse.move(0, 0);
      await page.screenshot({ path: join(output, filename) });
    };
    if (stage === "outage") {
      await page.getByRole("link", { name: "Product Catalog API outage" }).waitFor();
      await shot("overview.png");
      await page.getByRole("link", { name: "Services", exact: true }).click();
      await page.getByRole("cell", { name: "Unhealthy", exact: true }).waitFor();
      await shot("services.png");
    } else {
      await page.goto(`${origin}/#incidents/${incidentId}`);
      if (stage === "recovered") {
        await page.getByText("Service is healthy. Incident remains unresolved.").waitFor();
        await shot("recovery.png");
      } else {
        await page.getByText(/catalog health endpoint returned HTTP 503/).waitFor();
        await shot("report.png");
        await page.setViewportSize({ width: 390, height: 844 });
        assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), 390);
        await shot("incident-mobile.png");
      }
    }
    assert.deepEqual(errors, []);
  } finally {
    await browser.close();
  }
}
capture().catch(error => { console.error(error.message); process.exitCode = 1; });
