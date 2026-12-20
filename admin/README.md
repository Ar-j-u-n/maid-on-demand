# Admin portal (the operations team's web app)

The web app the Maid on Demand team runs the service from. They review professionals who apply, edit and suspend
professionals and customers, move, cancel and annotate bookings, look at a visit's before and after photos, settle
customers' reports, adjust Money, edit the catalogue, coupons, gift cards and pricing rules, and see every change
anyone made.

| | |
|---|---|
| Platforms | Chrome, Edge, Firefox, Safari 18+ (WebAssembly GC) |
| Talks to | the maid-booking server, which also serves it at `/admin/` |
| Code | `admin/` (pages and state holders in `commonMain`, the browser entry point in `wasmJsMain`); shares `core/` and `designsystem/` with the apps |

## Run it in 5 minutes

You need JDK 17; the build downloads the rest.

```bash
./gradlew runAdmin     # builds the portal, then starts ../maid-booking serving it (dev profile)
```

Open http://localhost:8080/admin/ and sign in as `9000000099` (owner) with the code **123456**. Three more demo
admins show the roles: `9000000081` operations, `9000000082` finance, `9000000083` support. Each sees every page
it may read, and buttons only where it may change something.

## App flow

The pages after the booking recorded in the apps' walkthrough, seen by the operations admin (`9000000081`;
`scripts/admin-walkthrough.cjs` takes them, `ADMIN_MOBILE` picks the admin). The screenshots are in
[docs/walkthrough/admin-web](../docs/walkthrough/admin-web).

**1. Dashboard and professionals.** Applications waiting, today's visits by state, money in and refunded.

| Dashboard | Professionals |
|---|---|
| ![](../docs/walkthrough/admin-web/01-dashboard.png) | ![](../docs/walkthrough/admin-web/02-professionals.png) |

**2. Bookings.** The walkthrough's booking with its before and after photos, and what the server stamped on each:
when, where the phone said it was (flagged when simulated or away from the address) and which phone.

| Bookings | A booking with its photos |
|---|---|
| ![](../docs/walkthrough/admin-web/03-bookings.png) | ![](../docs/walkthrough/admin-web/04-booking-with-photos.png) |

**3. Customers, support and the activity log.** A customer's signed-in phones (app, system, last use) can be
signed out one by one. Every change, by anyone, is in the activity log and can't be edited.

| Customer and devices | Support | Activity |
|---|---|---|
| ![](../docs/walkthrough/admin-web/05-customer-devices.png) | ![](../docs/walkthrough/admin-web/06-support.png) | ![](../docs/walkthrough/admin-web/07-activity.png) |

| Page | What you can do |
|---|---|
| Dashboard | Applications waiting, today's visits by state, money collected and refunded, what customers hold in Money |
| Professionals | Approve or reject an application, check papers, edit, suspend or reinstate, delete; their devices |
| Customers | Edit, suspend or reactivate, add or take off Money with a note the customer sees, delete; their devices |
| Bookings | Move to another free professional, cancel with the refund to the card or UPI or to Money, notes; the visit's photos |
| Support | Reports about visits, settled in one step, beside the visit's photos |
| Catalogue, Coupons, Gift cards, Rules | What the customer app sells and how it is priced, versioned |
| Activity | Every change by anyone, newest first |
| Admins | Who is on the team and in which role (owner only) |

Reject, suspend, delete, cancel and move all need a reason, which goes in the activity log. The portal never shows
a booking's start code: only the customer has it.

## Video

The portal isn't on video; the screenshots above show each page. The booking they show is the one in the apps'
videos ([main README](../README.md#video)).

## Architecture

```mermaid
flowchart LR
  subgraph Browser["Admin portal (Kotlin/Wasm in the browser)"]
    Pages["Pages<br/>(Compose Multiplatform, canvas)"] --> Models["State holders<br/>(StateFlow)"]
    Models --> Api["HttpAdminApi (core)"]
    Nav["Navigator<br/>#/bookings/{id}"] --> Pages
  end
  Api -->|"Bearer token from the tab's session storage"| S[("maid-booking<br/>/api/v1/admin/**")]
  S --> Audit[("Activity log")]
```

- **The same Kotlin as the apps.** The portal is Compose Multiplatform compiled to WebAssembly, using the apps' design
  system and `core` HTTP client, so a booking, a price or an error reads the same everywhere.
- **Addresses in the hash** (`#/bookings/<id>`), so the browser's back, reload and links work.
- **Roles are decided on the server.** Each admin endpoint declares an area (`@Area`); the server refuses what the
  role may not do, and the portal hides what the server would refuse. The single list of areas and roles is
  `domain/admin/AdminArea.java` on the server.
- **The session lives in the tab** (session storage): it survives a reload and ends when the tab is closed.

## Tech stack

| Layer | Choice | Why |
|---|---|---|
| Language | Kotlin 2.5, compiled to WebAssembly (`wasmJs`) | Shares models, HTTP client and design system with the apps |
| UI | Compose Multiplatform 1.13 | One component library for phones and the web |
| Network | Ktor 3.6 (browser fetch), kotlinx.serialization | The same client code as the apps |
| Dates | kotlinx-datetime with the js-joda time zone database | IST everywhere, whatever the browser's zone |
| Hosting | Static files served by the maid-booking server | No second server; same origin, so no CORS |

## Decisions and trade-offs

- **Compose for the web instead of a JavaScript framework.** One language and one design system across four
  clients, at the cost of a canvas-drawn page: browser find-in-page and text selection don't work, and the first
  load downloads the Wasm bundle.
- **Served by the API server.** Simple to run and no CORS; a production setup would put it behind a CDN.
- **Every change needs a reason** and lands in an append-only activity log, so the team can always answer "who did
  this and why".

## Tests

48 tests of the state holders and navigation against a fake admin API, on the JVM (the same common code the browser
runs):

```bash
./gradlew :admin:jvmTest        # also part of ./gradlew unitTests
```

The server's side (roles, areas, audit) is tested in `maid-booking` (`AdminApiTest`, `AdminRolesApiTest`, `AdminCatalogueApiTest`, `AccessRulesTest`).
There are no UI tests of the portal's pages.

## Known limits

- No UI tests of the pages; checked by hand and with the screenshots above.
- The catalogue editor picks from pictures the server already has; it can't upload new ones.
- English only.
- Needs a browser with WebAssembly GC (Chrome 119+, Firefox 120+, Safari 18+).

## How it was built

After both apps: sign-in and the professionals' review queue first, then customers, bookings and the activity log,
then roles, the catalogue, coupons, gift cards and rules, then support and the visit photos. The design system
gained the portal's side navigation, tables and form sheets, each with a catalogue entry. How AI tools were used is in
[AI_USAGE.md](../AI_USAGE.md).

## Reference

- [The admin portal in the main README](../README.md#the-admin-portal).
- [The server's admin endpoints, roles and demo admins](https://github.com/Ar-j-u-n/maid-booking/blob/main/README.md#roles-and-the-area-mechanism).
- [docs/DESIGN_SYSTEM.md](../docs/DESIGN_SYSTEM.md): the components.
