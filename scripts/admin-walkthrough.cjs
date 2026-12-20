// Screenshots of the admin portal for the README (docs/walkthrough/admin-web/), after maestro/run-walkthrough.sh has
// made a booking with photos. Signs in through the API as the dev admin, puts the session where the portal keeps it
// (the tab's session storage) and opens each page in Google Chrome, headless.
//
// Needs: the server on localhost:8080 (dev profile) serving the portal at /admin/, Google Chrome, and Playwright:
//   npm install -g playwright, then NODE_PATH="$(npm root -g)" node scripts/admin-walkthrough.cjs [booking-id]
// (default booking: the newest finished one, as the walkthrough leaves it)
const { chromium } = require("playwright");
const { mkdirSync } = require("node:fs");
const { join } = require("node:path");

const SERVER = process.env.SERVER ?? "http://localhost:8080";
const ADMIN = process.env.ADMIN_MOBILE ?? "9000000099";
const OUT = join(__dirname, "..", "docs", "walkthrough", "admin-web");

async function main() {
async function post(path, body, token) {
  const response = await fetch(SERVER + path, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: JSON.stringify(body),
  });
  if (!response.ok) throw new Error(`${path}: ${response.status} ${await response.text()}`);
  return response.json();
}

async function get(path, token) {
  const response = await fetch(SERVER + path, { headers: { Authorization: `Bearer ${token}` } });
  if (!response.ok) throw new Error(`${path}: ${response.status} ${await response.text()}`);
  return response.json();
}

const { challengeId } = await post("/api/v1/auth/code", { role: "ADMIN", mobile: ADMIN });
const signIn = await post("/api/v1/auth/verify", { challengeId, code: "123456" });

let bookingId = process.argv[2];
let customerId;
if (!bookingId) {
  // The newest finished booking: the one whose history has the latest entry.
  const bookings = await get("/api/v1/admin/bookings", signIn.token);
  let newest = 0;
  for (const b of bookings.filter((b) => b.visit === "COMPLETED")) {
    const detail = await get(`/api/v1/admin/bookings/${b.id}`, signIn.token);
    const last = Math.max(0, ...detail.history.map((h) => Date.parse(h.at)));
    if (last > newest) {
      newest = last;
      bookingId = b.id;
      customerId = b.customerId;
    }
  }
}
if (!bookingId) throw new Error("No booking found: run maestro/run-walkthrough.sh first, or pass a booking id");

mkdirSync(OUT, { recursive: true });
const browser = await chromium.launch({ channel: "chrome", headless: true });
const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 2 });
await context.addInitScript((session) => {
  sessionStorage.setItem("admin.token", session.token);
  sessionStorage.setItem("admin.account", session.account.id);
  sessionStorage.setItem("admin.mobile", session.account.mobile ?? "");
  if (session.account.name) sessionStorage.setItem("admin.name", session.account.name);
}, signIn);
const tab = await context.newPage();

async function shot(name, hash, waitMs = 3500) {
  await tab.goto(`${SERVER}/admin/#${hash}`);
  await tab.waitForTimeout(waitMs); // Compose draws on a canvas: there is no DOM to wait for
  await tab.screenshot({ path: join(OUT, `${name}.png`) });
  console.log(`${name}.png  #${hash}`);
}

await shot("01-dashboard", "/dashboard", 6000);
await shot("02-professionals", "/partners");
await shot("03-bookings", "/bookings");
await shot("04-booking-with-photos", `/bookings/${bookingId}`, 6000);
if (customerId) await shot("05-customer-devices", `/customers/${customerId}`);
await shot("06-support", "/support");
await shot("07-activity", "/activity");
await browser.close();
}

main().catch((error) => {
  console.error(error.message);
  process.exit(1);
});
