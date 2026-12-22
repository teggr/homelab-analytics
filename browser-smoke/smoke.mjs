// Real-browser collection smoke: built jar + local test site origins, no external services.
import { spawn } from "node:child_process";
import { mkdtempSync, rmSync, existsSync } from "node:fs";
import http from "node:http";
import { tmpdir } from "node:os";
import { join } from "node:path";
import assert from "node:assert/strict";
import { chromium } from "playwright";

const JAR = process.env.SMOKE_JAR || "../backend/target/backend-0.1.0-SNAPSHOT.jar";
const APP_PORT = Number(process.env.SMOKE_APP_PORT || 18080);
const SITE_PORT = Number(process.env.SMOKE_SITE_PORT || 18081);
const APP = `http://127.0.0.1:${APP_PORT}`;
const ALLOWED = `http://localhost:${SITE_PORT}`; // configured site hostname
const REJECTED = `http://127.0.0.1:${SITE_PORT}`; // same test server, unconfigured origin
const USER = "smoke-admin";
const PASS = "smoke-" + Math.random().toString(36).slice(2) + "-local-only";
const UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";

assert.ok(existsSync(JAR), `built jar not found: ${JAR} (run ./mvnw verify first)`);
const dataDir = mkdtempSync(join(tmpdir(), "homelab-smoke-"));
let siteKey = "";

const app = spawn("java", ["-jar", JAR, `--server.port=${APP_PORT}`, "--server.address=127.0.0.1"], {
  env: { ...process.env, HOMELAB_DATA_DIR: dataDir, HOMELAB_ADMIN_USERNAME: USER,
    HOMELAB_ADMIN_PASSWORD: PASS, HOMELAB_PUBLIC_URL: APP, HOMELAB_SECURE_COOKIE: "false" },
  stdio: ["ignore", "pipe", "pipe"],
});
let appLog = "";
app.stdout.on("data", (d) => (appLog += d));
app.stderr.on("data", (d) => (appLog += d));

const site = http.createServer((req, res) => {
  res.setHeader("Content-Type", "text/html");
  res.end(`<!doctype html><title>test site</title><h1>${req.url}</h1>` +
    `<script async src="${APP}/tracker.js" data-site="${siteKey}"></script>`);
}).listen(SITE_PORT, "127.0.0.1");

function rawRequest(method, headers, body) {
  return new Promise((resolve, reject) => {
    const req = http.request(`${APP}/api/collect`, { method, headers }, (res) => {
      res.resume();
      res.on("end", () => resolve({ status: res.statusCode, headers: res.headers }));
    });
    req.on("error", reject);
    req.end(body);
  });
}

async function waitForApp() {
  for (let i = 0; i < 120; i++) {
    if (app.exitCode !== null) throw new Error("app exited early:\n" + appLog);
    try { if ((await fetch(`${APP}/actuator/health`)).ok) return; } catch {}
    await new Promise((r) => setTimeout(r, 500));
  }
  throw new Error("app did not start:\n" + appLog);
}

const isCollect = (r) => r.url() === `${APP}/api/collect` && r.method() === "POST";
let failures = 0;
async function check(name, fn) {
  try { await fn(); console.log(`ok   ${name}`); }
  catch (e) { failures++; console.error(`FAIL ${name}\n${e.stack}`); }
}

let browser;
try {
  await waitForApp();
  browser = await chromium.launch();
  const admin = await (await browser.newContext({ userAgent: UA })).newPage();
  await admin.goto(`${APP}/login`);
  await admin.fill("#username", USER);
  await admin.fill("#password", PASS);
  await admin.click("button[type=submit]");
  await admin.waitForURL(`${APP}/`);

  await admin.goto(`${APP}/sites/new`);
  await admin.fill("#hostname", "localhost");
  await admin.fill("#excluded", "/private/*");
  await admin.click("form.site-form button[type=submit]");
  await admin.waitForURL(`${APP}/`);
  await admin.click("a.card-link");
  const siteUrl = admin.url();
  const editUrl = siteUrl.replace(/(\/sites\/[^/?]+).*/, "$1/edit");
  await admin.goto(editUrl);
  const snippet = await admin.locator(".install-box code").innerText();
  siteKey = /data-site="([0-9a-f]+)"/.exec(snippet)?.[1];
  assert.ok(siteKey, "install snippet carries the site key: " + snippet);
  assert.ok(snippet.includes(`${APP}/tracker.js`), "snippet uses configured public URL");

  const pageviews = async () => {
    await admin.goto(siteUrl);
    return Number(await admin.locator("div:has(> span:text-is('Pageviews')) > strong").innerText());
  };
  const visit = async (ctxOptions, url, { init } = {}) => {
    const ctx = await browser.newContext({ userAgent: UA, ...ctxOptions });
    if (init) await ctx.addInitScript(init);
    const page = await ctx.newPage();
    const sent = [];
    page.on("request", (r) => isCollect(r) && sent.push(r));
    const failed = [];
    page.on("requestfailed", (r) => isCollect(r) && failed.push(r));
    const responses = [];
    page.on("response", (r) => isCollect(r.request()) && responses.push(r));
    await page.goto(url);
    await page.waitForLoadState("load");
    await page.waitForTimeout(1500);
    await ctx.close();
    return { sent, failed, responses };
  };

  assert.equal(await pageviews(), 0, "dashboard starts empty");

  await check("allowed origin: browser collects and dashboard updates", async () => {
    const r = await visit({}, `${ALLOWED}/`);
    assert.equal(r.responses.length, 1);
    assert.equal(r.responses[0].status(), 204);
    assert.equal(r.responses[0].headers()["access-control-allow-origin"], ALLOWED);
    assert.equal(await pageviews(), 1);
    await visit({}, `${ALLOWED}/second`);
    assert.equal(await pageviews(), 2);
  });

  await check("rejected origin: browser collection blocked, no pageview", async () => {
    const r = await visit({}, `${REJECTED}/`);
    assert.equal(r.responses.filter((x) => x.status() === 204).length, 0);
    assert.equal(r.failed.length, 1, "preflight/CORS failure expected");
    assert.equal(await pageviews(), 2);
  });

  await check("rejected origin: preflight has no CORS grant, non-preflight POST is 403", async () => {
    const body = JSON.stringify({ site: siteKey, path: "/x" });
    const pre = await rawRequest("OPTIONS", { Origin: REJECTED, "Access-Control-Request-Method": "POST",
      "Access-Control-Request-Headers": "content-type" });
    assert.ok(!pre.headers["access-control-allow-origin"]);
    const post = await rawRequest("POST", { Origin: REJECTED, "Content-Type": "application/json" }, body);
    assert.equal(post.status, 403);
    assert.ok(!post.headers["access-control-allow-origin"]);
    const noOrigin = await rawRequest("POST", { "Content-Type": "application/json" }, body);
    assert.equal(noOrigin.status, 403);
    const badKey = await rawRequest("POST", { Origin: ALLOWED, "Content-Type": "application/json" },
      JSON.stringify({ site: "nope", path: "/x" }));
    assert.equal(badKey.status, 403);
    assert.equal(await pageviews(), 2);
  });

  await check("control: excluded path is not counted", async () => {
    const r = await visit({}, `${ALLOWED}/private/area`);
    assert.equal(r.responses.map((x) => x.status()).join(), "400");
    assert.equal(await pageviews(), 2);
  });

  await check("control: Do Not Track sends nothing", async () => {
    const r = await visit({}, `${ALLOWED}/dnt`, {
      init: () => Object.defineProperty(Navigator.prototype, "doNotTrack", { get: () => "1" }) });
    assert.equal(r.sent.length, 0);
    assert.equal(await pageviews(), 2);
  });

  await check("control: bot/headless user agent is not counted", async () => {
    const r = await visit({ userAgent: "Mozilla/5.0 HeadlessChrome/120.0 Safari/537.36" }, `${ALLOWED}/bot`);
    assert.equal(r.sent.length, 0);
    const server = await rawRequest("POST", { Origin: ALLOWED, "Content-Type": "application/json",
      "User-Agent": "Googlebot/2.1" }, JSON.stringify({ site: siteKey, path: "/bot" }));
    assert.equal(server.status, 400);
    assert.equal(await pageviews(), 2);
  });
} catch (e) {
  failures++;
  console.error(e.stack + "\n--- app log ---\n" + appLog.slice(-3000));
} finally {
  await browser?.close();
  site.close();
  app.kill();
  rmSync(dataDir, { recursive: true, force: true });
}
process.exit(failures ? 1 : 0);
