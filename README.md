# Maid on Demand

Book a cleaner, cook or dishwasher for a visit at home, anywhere in India. Four projects make one service:

| Project | Who uses it | What it is | README |
|---|---|---|---|
| **Maid on Demand** | Households | Android and iOS app: address, book, pay (simulated), follow the visit, photos | [shared/README.md](shared/README.md) |
| **MoD Partner** | Professionals | Android and iOS app: accept, go, arrive, photos, start code, finish, earnings | [partner/README.md](partner/README.md) |
| **Admin portal** | The operations team | Web app: review professionals, bookings, refunds, support, roles, audit | [admin/README.md](admin/README.md) |
| **maid-booking** | All three | Spring Boot server: every rule, the API (Swagger), storage | [maid-booking README](https://github.com/Ar-j-u-n/maid-booking#readme) |

The three Kotlin clients are one Kotlin Multiplatform project (this folder) sharing a core and a design system;
the server is its own Maven project beside it. Every README follows [one template](docs/README_TEMPLATE.md).

The server is in its own repository. Clone both into one folder, so the `cd ../maid-booking` commands below work:

```bash
git clone https://github.com/Ar-j-u-n/maid-on-demand.git
git clone https://github.com/Ar-j-u-n/maid-booking.git
```

The customer app builds and runs without the server (it has a backend built in); the partner app and the admin
portal need it.

**Reviewing?** [Run it in 5 minutes](#run-it-in-5-minutes) has an Android app to install without building anything,
and the steps to run all four projects together. The [videos](#video) show one booking from both sides.

## The brief, and where each part is

| The brief asks for | Where it is |
|---|---|
| KMP + Compose Multiplatform app for Android and iOS, shared UI, state, domain and data | `shared/`, `core/`, `designsystem/`; platform code only for storage, HTTP engine, location, camera, secrets |
| Services, Bengaluru localities, 8+ professionals, 60-minute visits 7 AM to 9 PM, IST everywhere | [Demo login and seed data](#demo-login-and-seed-data), [Assumptions](#assumptions); `AppClock` is the only "now" |
| Simulated UPI or card, no real payment SDK, no real card details | [Assumptions](#assumptions), *Payments*: test tokens and a demo UPI ID only |
| Login, search with filters, results, profile, review and pay, confirmation, my bookings, cancel | **Choose your professional** in the [customer app](shared/README.md#app-flow) |
| Double-tap and idempotency, slot taken, timeout vs declined vs unknown, backoff, process death, offline, empty and invalid input | [DESIGN.md](DESIGN.md) Part A, sections 3 and 4; [Done](#done), *Reliability* |
| A developer menu that makes the backend fail and slow down | [Using the simulator (developer menu)](#using-the-simulator-developer-menu) |
| In-process fake backend with latency, failures, conflicts and idempotency | `builtin/` (the default for a fresh build), checked against the real server by `BackendContract` |
| Injected clock for deterministic IST slot tests | `AppClock`; slot tests in `core` |
| minSdk 26+, latest target SDK, one Gradle command, no keys or setup | [Prerequisites](#prerequisites), [Commands](#commands) |
| Unit tests for slots, search, the booking and payment state machine, idempotency, cancellation, view models | [Tests](#tests) below |
| README, DESIGN.md (Parts A and B), AI_USAGE.md | this file, [DESIGN.md](DESIGN.md), [AI_USAGE.md](AI_USAGE.md) |
| Clean Git history | One commit per part of the project ([history](https://github.com/Ar-j-u-n/maid-on-demand/commits/main)), not one per change ([Left out](#left-out)) |

Beyond the brief, and each described in its project's README: the partner app, the admin portal and the server,
a cart with several tasks per visit, pan-India addresses, Money (an in-app balance), live tracking, before and
after visit photos stamped by the server, support and refunds, roles for the admin team, device details and
integrity checks, and secure token storage.

## Run it in 5 minutes

**Without building anything, on an Android phone (8.0 or newer).** Download `MaidOnDemand-customer-1.0.apk` from the
[latest release](https://github.com/Ar-j-u-n/maid-on-demand/releases/latest) and open it on the phone (allow
installs from your browser or Files when Android asks). Sign in with any Indian mobile number and the code
**123456**, add an address, add a service, pick a time and pay with the demo UPI ID (**Use demo ID**) or the test
card 4242 4242 4242 4242. The backend is built into the app, so no server is needed, and no money moves.

**From source.** You need JDK 17 and the Android SDK (or Xcode 26+ on a Mac). Nothing else: no keys, accounts or
server.

```bash
./gradlew runAndroid      # the customer app on a running emulator or phone (built-in backend)
./gradlew runIos          # the same on an iPhone simulator
./gradlew unitTests       # every app test on the JVM
```

Sign in with any Indian mobile number and the code **123456**.

### The whole system

One booking from the customer app to the professional's app, with the operations team watching in the admin
portal, on one laptop. You need JDK 17, Android Studio with an emulator running (Android 8.0 or newer), and Chrome,
Edge, Firefox or Safari 18+. About 15 minutes; `maestro/run-walkthrough.sh` does the same by itself
([App flow](#app-flow)).

1. Clone both repositories into one folder ([above](#maid-on-demand)) and open a terminal in `maid-on-demand`.
2. Start the server with the admin portal, and leave it running:

   ```bash
   scripts/run-admin.sh --booking-changes.on-the-way-from-minutes=10080
   ```

   The first start builds the portal and the server (a few minutes). The flag lets a professional set off for any
   visit in the coming week instead of only in the 3 hours before it, so a visit booked for tomorrow can be
   followed through today. Open http://localhost:8080/admin/ and sign in as `9000000099` with **123456**.
3. In the emulator, set its location to Bengaluru: **⋯ (Extended controls) → Location**, search for
   "Indiranagar, Bengaluru", then **Set location**. In a second terminal, install both apps:

   ```bash
   ./gradlew :androidApp:installDebug -Pmaid.backend=server   # the customer app, on the server instead of its built-in backend
   ./gradlew :partnerAndroidApp:installDebug                  # the partner app
   ```

4. **Customer app (Maid on Demand).** Sign in with `9876543210` and **123456**. **Use current location** (allow
   location access) **→ Confirm location**, add a flat number, **Save address**. Add **Sweeping & Mopping**,
   **Go to cart**, **Schedule for later**, pick a time, then pay with **Use demo ID** or the test card. The confirmation names the professional and shows a
   4-digit start code.
5. **Partner app (MoD Partner).** Sign in with that professional's number from
   [the table](#demo-login-and-seed-data) and **123456**. Open the request under **New**, then **Accept**,
   **I'm on my way**, **I've arrived**, a before photo (**Take photo**), **Enter start code** with the customer's code,
   an after photo, and **Finish visit**.
6. **What to look at.** The customer app follows each step and shows both photos, stamped by the server. In the admin
   portal, **Bookings** has the visit with its photos and where each was taken, and **Activity** lists every change.

## App flow

One booking, from both sides, recorded by `maestro/run-walkthrough.sh`: the customer on an iPhone simulator, the
professional on an Android emulator, against the server. Every step of each side, with its screenshot, is in that
app's README; these are the moments where the two meet.

| Customer books and pays | Professional gets the request | Before photo, then the start code | Customer sees the photos, stamped |
|---|---|---|---|
| ![](docs/walkthrough/customer-ios/14-booked-with-start-code.png) | ![](docs/walkthrough/partner-android/04-request-details.png) | ![](docs/walkthrough/partner-android/10-wrong-code-refused.png) | ![](docs/walkthrough/customer-ios/20-photo-with-watermark.png) |

To run it yourself: Maestro, a booted iPhone simulator with the customer app (server backend), an Android emulator
with the partner app, and the server started with `--spring.profiles.active=dev
--booking-changes.on-the-way-from-minutes=10080`; then `maestro/run-walkthrough.sh`. It fails at the first step that
doesn't behave, so it is also the end-to-end test.

## Video

The booking above, from each side. Trimmed from the ten stage recordings of `maestro/run-walkthrough.sh`: waits and still screens are cut short, every
action is kept at its real speed, and a band above the phone names each step.

**Customer app (iPhone simulator), 1 min 12 s**

<!-- customer-walkthrough.mp4 -->
https://github.com/user-attachments/assets/7aad9086-c3a4-4566-8f23-d2baa4b6d2a3

**Partner app (Android emulator), 54 s**

<!-- partner-walkthrough.mp4 -->
https://github.com/user-attachments/assets/3d96ce7a-5946-4ae1-a072-583ea5a9a910

## Architecture

```mermaid
flowchart LR
  subgraph KMP["maid-on-demand (Kotlin Multiplatform)"]
    C["Customer app<br/>shared/ + androidApp, iosApp"]
    P["Partner app<br/>partner/ + partnerAndroidApp, partnerIosApp"]
    A["Admin portal<br/>admin/ (Kotlin/Wasm)"]
    DS["designsystem/<br/>tokens, components, catalogue"]
    CORE["core/<br/>models, HTTP clients, repositories,<br/>checkout state machine"]
    B["builtin/<br/>the backend inside the customer app"]
    C --> CORE
    P --> CORE
    A --> CORE
    C --> DS
    P --> DS
    A --> DS
    C -.->|"default for a fresh build"| B
  end
  CORE -->|"HTTPS, Bearer, Idempotency-Key, X-Client-*"| S[("maid-booking<br/>Spring Boot 3.5")]
  S --> DB[("In memory, or PostgreSQL")]
```

- **One core for three clients.** Models, the HTTP client, repositories and the checkout state machine are written
  once in `core`; every screen is made of `designsystem` components with a catalogue entry.
- **The server owns the rules.** Prices, holds, refunds, dispatch, the visit's states and what each role may do are
  decided on the server; the apps show what it allows. The customer app's words, Home and shop come from the server.
- **Money is safe by construction.** Hold, then pay, each with its own idempotency key; an unknown outcome is polled,
  never paid again (`CheckoutEngine`; [DESIGN.md](DESIGN.md), Part A).

Start with [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the code; [DESIGN.md](DESIGN.md) has the state
machines, the sequence diagrams with failure paths and the production plan.

## Tech stack

| Layer | Choice |
|---|---|
| Apps | Kotlin 2.5, Compose Multiplatform 1.13, Material 3, AndroidX lifecycle and navigation, Ktor 3.6, kotlinx.serialization, coroutines and datetime, Coil 3 |
| Android | AGP 9.5, compile and target SDK 37, minSdk 26, R8 for release |
| iOS | Xcode 26+, SwiftUI shell hosting Compose, deployment target 15.3 |
| Web | Kotlin/Wasm, served by the server at `/admin/` |
| Server | Java 17, Spring Boot 3.5, JDBC, Flyway, PostgreSQL (optional), springdoc-openapi |
| Tests | kotlin.test, Compose UI tests on the JVM, Kover; JUnit 5 and MockMvc; Maestro end to end |

## Decisions and trade-offs

- **A backend inside the app** so the brief's "one Gradle command, no setup" holds and every failure can be produced
  on demand; the same scenarios run against the real server (`scripts/contract-test.sh`) so the two don't drift.
- **Kotlin for the admin portal too**, so four clients share one design system and one HTTP client; the cost is a
  canvas-drawn web page.
- **Server-driven customer app**, so words and the shop change without a release; the partner app and portal keep
  English in code for now.
- **Simulated payments, SMS and pushes**, behind ports shaped like the real providers.

More, with what each costs: [DESIGN.md](DESIGN.md), Part A, *Trade-offs*.

## Tests

| Where | Count | Command |
|---|---|---|
| Apps (`core` 237, `builtin` 31, `shared` 119, `partner` 81, `admin` 48) | 516, 8 skipped without a live server | `./gradlew unitTests` |
| Server | 541 | `cd ../maid-booking && ./mvnw test` |
| Built-in backend and server, same scenarios | 6 | `scripts/contract-test.sh` |
| Both apps on devices, end to end | 10 stages | `maestro/run-walkthrough.sh` |

Counted on 20 December 2026. What each suite covers: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#tests).

**CI** ([.github/workflows/ci.yml](.github/workflows/ci.yml), GitHub Actions, Linux) runs on every pull request and
every push to main: `./gradlew unitTests` with coverage, then both Android debug apps and the admin portal. The run's
summary page lists the test counts and the coverage. Run by hand (**Actions → CI → Run workflow**), it also keeps both
debug APKs for 3 days, and can run the iOS tests on a macOS machine. The server has its own CI, with PostgreSQL. The
contract test and the walkthrough run on a laptop only. Dependabot opens pull requests for Gradle and GitHub Actions
updates ([.github/dependabot.yml](.github/dependabot.yml)).

**Releases** ([.github/workflows/release.yml](.github/workflows/release.yml)): pushing a version tag, `v` + the apps'
`versionName` (`git tag -a v1.0 -m "Maid on Demand 1.0" && git push origin v1.0`), runs the unit tests and publishes
both Android debug apps as a [GitHub Release](https://github.com/Ar-j-u-n/maid-on-demand/releases), with checksums
and the notes in `.github/release-notes.md`. Nothing goes to Google Play or the App Store.

## Known limits

- Payments, SMS codes and pushes are simulated.
- OpenStreetMap's free tiles are for testing only.
- Device integrity checks are wired but off until the apps are published.
- English only; no dark theme or tablet layouts.
- The full list, with workarounds: [Known issues](#known-issues).

## How it was built

In stages, each ending with the whole test suite passing and the apps checked on a phone and a simulator: the
brief's customer app with its built-in backend first, then the server, the partner app, the redesign with the cart
and server-driven screens, the admin portal, Money and pan-India addresses, tracking, support and refunds, then the
production work (rate limits, several servers, pushes, secure storage, device details, visit photos). Rules every
change must keep are in [CLAUDE.md](CLAUDE.md); how AI tools were used is in [AI_USAGE.md](AI_USAGE.md).

## Reference

The sections below are the brief's README contents in detail: [Prerequisites](#prerequisites),
[Commands](#commands), [Demo login and seed data](#demo-login-and-seed-data),
[the developer menu](#using-the-simulator-developer-menu), [Assumptions](#assumptions), [Done](#done),
[Left out](#left-out), [Known issues](#known-issues) and [Project layout](#project-layout), plus the partner app,
the admin portal, security and app updates.

## Prerequisites

| For | You need |
|---|---|
| Everything | JDK 17 (tested with Azul Zulu 17.0.18; `java -version`). The Gradle wrapper downloads Gradle 9.9.4; Kotlin 2.5.0 and AGP 9.5.3 come with the build. |
| Android | Android SDK at Android Studio's default `~/Library/Android/sdk`, or `sdk.dir` in `local.properties`. The build uses platform `android-37.2` (compile and target SDK 37) and downloads it if missing. A device or emulator on Android 8.0 (API 26) or newer. |
| iOS | macOS with Xcode 26 or newer (tested with Xcode 27.3) and an iPhone simulator (tested: iPhone 17, iOS 26.4). No CocoaPods. |
| Server (optional) | Only for the partner app, the admin portal, or the customer app switched to the server: see `../maid-booking/README.md` (Java 17, `./mvnw`). |

## Commands

```bash
./gradlew unitTests        # all 516 unit tests on the JVM (journey UI tests included), plus a live-server test that's skipped without MAID_BOOKING_URL
./gradlew :shared:jvmTest :partner:jvmTest --tests '*JourneyTest*'   # only the journey UI tests (real screens, no device)
./gradlew koverHtmlReport  # the same tests with coverage: build/reports/kover/html/index.html (./gradlew koverLog prints totals)
./gradlew runAndroid       # build, install and open the customer app on the connected device or running emulator
./gradlew runIos           # build with xcodebuild and open the customer app on an iPhone simulator (macOS)
                           #   pick one: SIMULATOR_ID=<udid> ./gradlew runIos
./gradlew runPartnerAndroid   # the same for the partner app
./gradlew runPartnerIos
./gradlew runAdmin            # build the admin portal and serve it from ../maid-booking at localhost:8080/admin/

./gradlew :androidApp:assembleDebug :partnerAndroidApp:assembleDebug   # APKs only
./gradlew :core:iosSimulatorArm64Test :shared:iosSimulatorArm64Test    # the same tests on iOS (Kotlin/Native)
```

**Android, step by step.** `./gradlew :androidApp:assembleDebug` builds
`androidApp/build/outputs/apk/debug/androidApp-debug.apk`; install it with
`adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk` and open **Maid on Demand**, or launch it
with `adb shell monkey -p com.maidondemand.app -c android.intent.category.LAUNCHER 1`. `./gradlew runAndroid` does all
three. Minimum Android version: 8.0 (API 26).

**iOS, step by step.** `./gradlew runIos` builds with `xcodebuild` and opens the app on a booted iPhone simulator.
Or open `iosApp/iosApp.xcodeproj` in Xcode, pick an iPhone simulator and press Run. There is no one-time setup.

**Configuration.** None is needed: no API keys, accounts, environment variables or files to create. Optional:
`-Pmaid.backend=server` (or `maid.backend` in `gradle.properties`) makes a fresh debug build start on the
maid-booking server instead of the built-in backend. `-Pmaid.developerTools=false` builds the partner Android
debug app without its developer tools (server switch, catalogue, pretend update, photo library), as the walkthrough
videos are recorded.

You can also open the project in Android Studio and run `androidApp` or `partnerAndroidApp`, or open
`iosApp/iosApp.xcodeproj` or `partnerIosApp/iosApp.xcodeproj` in Xcode and run. Xcode builds the Kotlin
framework itself through a build phase.

## Demo login and seed data

Sign in with any valid Indian mobile number: 10 digits starting with 6, 7, 8 or 9 (for example
`9876543210`), then the code **123456**. No SMS is sent: the built-in backend, and the server in its `dev` profile,
accept only that code. A code lasts 5 minutes and allows 5 tries; **Resend code** unlocks after 30 seconds.

Bengaluru has nine professionals, three per area. Prices are flat INR for a 60-minute visit. On the built-in backend
some of them also do laundry, babysitting or elder care, so every service in the shop can be booked.

| Area | Professional | Partner login | Rating (reviews) | Hours (IST) | Cleaning | Cooking | Dishwashing |
|---|---|---|---|---|---|---|---|
| Indiranagar | Asha Nair | `9000000001` | 4.8 (214) | 7 AM–9 PM | ₹449 | ₹549 | ₹299 |
| Indiranagar | Lakshmi Gowda | `9000000002` | 4.9 (388) | 7 AM–3 PM, Sundays off | ₹499 | — | ₹349 |
| Indiranagar | Farida Begum | `9000000003` | 4.4 (96) | 10 AM–9 PM | — | ₹599 | ₹279 |
| Koramangala | Meena Raj | `9000000004` | 4.7 (167) | 7 AM–9 PM | ₹429 | ₹529 | — |
| Koramangala | Ravi Kumar | `9000000005` | 4.2 (58) | 7 AM–7 PM | ₹349 | — | ₹249 |
| Koramangala | Sunita Devi | `9000000006` | 4.6 (241) | 7 AM–9 PM, Wednesdays off | ₹399 | ₹579 | ₹299 |
| HSR Layout | Kavya Reddy | `9000000007` | 4.8 (153) | 7 AM–9 PM | ₹469 | — | ₹319 |
| HSR Layout | Prakash Shetty | `9000000008` | 4.3 (72) | 7 AM–1 PM | — | ₹499 | ₹259 |
| HSR Layout | Geetha Pillai | `9000000009` | 4.5 (119) | 12 PM–9 PM, Mondays off | ₹419 | ₹489 | ₹289 |

Other cities: the server has three professionals each in Mumbai, Delhi, Hyderabad, Chennai, Pune, Kolkata and
Ahmedabad (partner logins
`9000000201` to `9000000221`). The app knows 30 cities (see [docs/PAN_INDIA.md](docs/PAN_INDIA.md)); an address in
one with nobody yet, or outside the list, shows "We're not in … yet" with **Notify me**.

On the built-in backend, bookings, addresses and Money are kept on the device across restarts. On the server they
live in memory (gone when it restarts) or, with the `postgres` profile, in PostgreSQL.

## Using the simulator (developer menu)

Debug builds only: a release build has no developer menu, adds no simulated delay and always uses its own server
address. Open it from **Account → Developer menu**, or by
tapping the strip that appears under the status bar while a simulation is on. **Backend** chooses the built-in
backend or the maid-booking server (switching signs you out). Simulations wrap every request, on either backend.

| Setting | What happens | Where to see it |
|---|---|---|
| Latency: None / Normal (0.3–0.9 s) / Slow (2–5 s) | Delay added around every request | Spinners and progress text everywhere |
| Offline | Every request fails before leaving the phone | Offline banner and offline states; screens reload by themselves when you switch back |
| Server error 500 | The request fails with HTTP 500 | Retried 3 times with backoff; "Retrying (attempt 2 of 3)" at checkout |
| Timeout | The server **does the work** but the response is lost; the client times out after 7 s | Checkout retries with the same idempotency key: one hold, one charge |
| Slot conflict | A real booking by `someone-else` takes your slot just before your hold | "This slot was just booked", then "Pick another time" |
| Payment declined | Paid with an instrument the backend's mock gateway declines (also: the decline test card, 4000 0000 0000 0002) | "Payment declined. You haven't been charged." Retry, optionally with the other method |
| Payment pending (built-in only) | The bank doesn't answer at once | "Confirming payment", then confirmed after about 8 s |

Each failure can be **Off**, **Next call** (fires once, then switches itself off) or **Every call**.
Settings persist across restarts of a debug build. **Turn all simulations off** keeps the server address.

Scenarios worth trying:

1. **Double tap Pay.** Only one hold and one payment are created.
2. **Timeout (Next call)** during checkout. The first payment response is lost. The retry reuses the key,
   so the server returns the original charge instead of making a second.
3. **Offline** on the results screen, then back online. The list reloads without a tap.
4. **Cancel** an upcoming visit. The slot reappears on the professional's profile immediately.
   Cancelling again from a stale screen shows "This booking is already cancelled."

## App updates (soft and hard)

Both apps ask the backend at start, and when they come back on screen (at most every four hours), whether their
build is current (`GET /api/v1/app/version`, configured on the server under `app-versions.*`; see its README).
The build is the platform's own: `versionName`/`versionCode` on Android, `CFBundleShortVersionString`/
`CFBundleVersion` on iOS.

- **Soft** (a newer build is out): the "Update available" sheet with what's new, Later and Update. Later hides it
  until a newer release; Profile's **Check for updates** shows it again.
- **Hard** (this build is below the lowest supported): a full page over the whole app with only Update. Back does
  nothing.
- **None**, or a check that fails (offline, server away): nothing shows and nothing waits for it.

Update opens the store: the Play Store app for this package on Android (or the web page), the App Store link on
iOS. Profile (customer) and Account (partner) show **App version 1.0 (1)** with **Check for updates**.

To try it:

- **Customer app:** Developer menu → **App update** → None / Soft / Hard. Works on either backend, and offline. Back
  leaves a pretend hard update; set it to None to stop.
- **Partner app (debug builds):** Account → **Pretend update** → None / Soft / Hard.
- **For real, from the server:** start it with `--app-versions.customer.android.latest-build=2` (soft) and
  `--app-versions.customer.android.minimum-build=2` (hard), or the same under `partner.` or `ios`.
  The built-in backend answers as the server's defaults do (version 1.0, build 1, never an update).

**Google Play in-app updates, later.** Everything goes through `AppUpdater` (`core/release/Releases.kt`). A
`PlayInAppUpdater` on Android would implement it with Play Core's `AppUpdateManager`: a flexible update for soft, an
immediate one for hard, and the store page when Play has no update for this install. It needs the app on Google
Play (Play signing) and the Play Core library, so neither is added yet. Pass it instead of `AndroidAppUpdater` in
`MaidOnDemandApp` and `PartnerApplication`; nothing else changes.

## Device details and device integrity

Every request the apps and the portal send to the server says which app and phone sent it: app, version and build,
platform and OS version, maker and model, language, time zone and a random install id made on first launch
(`X-Client-*` and `X-Install-Id` headers). No hardware identifiers: no IMEI, serial, MAC, Android ID or advertising id.
The server logs them on every line of the request and keeps the latest with the signed-in session, so the portal's
customer and professional pages list their **Devices** and can sign one out.

- One place: `core/device`. `DeviceContext` is built once per process by the platform (`androidDeviceContext`,
  `iosDeviceContext`, the portal's `browserDevice`) from what the update checker already knows (`InstalledApp`), and
  every HTTP client installs `identifyDevice(device, attestation)` (`DeviceHeaders.kt`).
- **Integrity seam, switched off.** Sensitive calls (partner sign-in, "I've arrived", starting a visit, topping up
  Money, buying a gift card, using a referral code) are marked `sensitive(SensitiveAction.…)`, which asks
  `DeviceAttestation` for a token to send as `X-Device-Attestation`. `PlayIntegrityAttestation` and
  `AppAttestAttestation` answer "unavailable" until the apps are published and signed; their KDoc and the server
  README (*Devices and device integrity*) say how to switch them on. The server decides per action whether a missing
  or failed proof is ignored, recorded or refused (`integrity.actions`, all off).
- Privacy: [docs/DEVICE_DATA.md](docs/DEVICE_DATA.md) says what is collected, why, how long it is kept, and what the
  Play data-safety form and the App Store privacy labels must list.

## Using the maid-booking server

The partner app and the admin portal always talk to the `maid-booking` service (a sibling folder, Spring Boot 3.5);
the customer app does when it's switched to the server (**Developer menu → Backend**, or a build with
`-Pmaid.backend=server`). Everything the customer sees, words and photos included, comes from it; the built-in
backend carries a copy of the same words and photos.

1. Start the server: `cd ../maid-booking && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev` (port 8080).
   The `dev` profile gives the sign-in code 123456 and the admin number 9000000099; without it the server
   refuses to start until a real `AUTH_TOKEN_SECRET` is set. It starts with the professionals above
   (`demo-data.seed=true`).
2. The app's address defaults to `http://10.0.2.2:8080` on the Android emulator and `http://localhost:8080` on the
   iOS simulator. On a phone over USB, run `adb reverse tcp:8080 tcp:8080`. In a debug build the developer menu
   can point the app at another address (**Save and check connection**); plain HTTP works only to the computer
   itself (see *Security*), so use HTTPS for any other address.

Sign-in is the server's code sign-in: the app keeps the token it returns and sends it with every call, and the
server checks that each booking belongs to the signed-in customer. When the server refuses a token (401), the app
signs out and asks again. Run the server with `--spring.profiles.active=dev,postgres` to keep data across
restarts (see its README).

To run the client against a live server: `MAID_BOOKING_URL=http://localhost:8080 ./gradlew :core:jvmTest --tests '*LiveServerSmokeTest*'`.
Without the variable the test is reported as skipped, so `unitTests` never needs a server. It signs in as
`9876543210`, so a second run within 30 seconds is refused by the resend limit.

### Contract tests

One set of scenarios (`builtin/src/jvmTest/.../contract/BackendContract.kt`) runs against both backends through the
interfaces the apps call (`MaidApi`, `StoreApi`, `PartnerApi`), so the built-in backend and the server can't drift
apart unnoticed: sign-in with the demo code and a saved address; booking and paying with the demo card (a start code
comes back); the decline card (no charge, no booking); cancelling two days ahead (all of it back, to the card or into
Money); and a partner (Asha, `9000000001`) accepting, setting off, arriving, taking a before photo and starting the
visit (refused with a wrong code, then without the photo, and let in with both), then taking an after photo and
finishing it, which the customer sees on the booking. They use the demo logins and simulated payments only.

- `./gradlew unitTests` runs them against the built-in backend (`BuiltInContractTest`). The partner scenario is
  skipped there, as the built-in backend has no partner side; the server's run (`ServerContractTest`) is skipped
  without a server, and the build says so.
- `scripts/contract-test.sh` builds the server's jar from `../maid-booking` if it is missing or out of date, starts it
  on port 18081 (dev profile, in memory), runs `ServerContractTest` against it and stops it again. Its exit code is
  the tests'.
- Against a server you already run: `MAID_CONTRACT_SERVER=http://localhost:18081 ./gradlew :builtin:jvmTest --tests
  '*ServerContractTest' --rerun`. Each scenario signs in afresh and books its own visit, so start that server with
  `--auth.resend-after-seconds=0 --auth.max-codes-per-hour=1000` (the demo customer signs in six times a run) and
  `--booking-changes.on-the-way-from-minutes=10080` (else the partner scenario is skipped outside the three hours
  before Asha's next free time).

## The partner app

Unlike the customer app, the partner app always needs the maid-booking server: a professional's jobs only make sense on the shared server.

1. Start the server: `cd ../maid-booking && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`.
2. Run `./gradlew runPartnerAndroid` (or `runPartnerIos`). The server address defaults to
   `http://10.0.2.2:8080` on the Android emulator and `http://localhost:8080` on the iOS simulator; change
   it with **Server** on the sign-in screen.
3. Sign in with a professional's number, then the code **123456** (the server logs it instead of sending an
   SMS). `9000000001` is Asha Nair, then in table order up to `9000000009` (Geetha Pillai). Any other number
   signs up: see *Joining* below.

To see the two apps work together:

1. In the customer app, switch to the server (**Developer menu → Backend → Server**) and book Asha
   (Indiranagar, cleaning). The confirmation says "Waiting for Asha to accept" and shows a start code.
2. In the partner app, the job appears under **New** within 15 seconds, with the payout (the price less
   a 20% commission). Open it and tap **Accept**; the customer's booking turns "Confirmed".
   **Decline** instead refunds the customer in full.
3. Once the professional taps **I'm on my way** and **I've arrived**, the visit asks for **before photos** (1 to 4)
   of the home as it was found. **Enter start code** waits, saying how many are still needed, then asks for the
   customer's code (from 15 minutes before the visit, or any time after "I've arrived"). A wrong code is refused;
   the right one starts the visit, and the customer app shows it in progress.
4. After the work, the professional takes **after photos** (1 to 4); **Finish visit** waits for them, then completes
   it. It moves to **Past**, and **Earnings** counts it. The customer sees both rows of photos on the booking.

**Visit photos.** The camera opens from the photos card's **Take photo** tile; each photo is made smaller on the phone
(longest side 1600 px, JPEG at 80%), turned upright, and sent with where the phone is; which phone it is comes
from the device details every request carries. The server checks, stamps and keeps it (see the server README, *Visit photos*). A photo that
fails to send stays on the phone, dimmed, until it is tapped to send again or removed; a photo can be removed for a
retake until its step is over. Debug builds also offer **Pick from library** (and use the library on a simulator
without a camera); release builds are camera only, so an old photo can't stand in for today's visit. The first photo
asks for camera access (`CAMERA` on Android, `NSCameraUsageDescription` on iOS).

**Where the phone is.** "I've arrived" sends a location fix, asking for location access if it wasn't given, and so
do "I'm on my way" (when a fix comes within 3 seconds) and every point shared on the way. Each carries whether the
phone says the location is simulated (Android `Location.isMock`, iOS `isSimulatedBySoftware`). The server's dev
profile ignores both; in production it refuses "I've arrived" from a simulated location or far from the address
(see the server README, *A genuine arrival*). On a simulator, set the simulated location to the customer's address,
or start the server with the dev profile.

**Availability** edits working days, hours, the services offered and a price for each, in four short steps
with a progress bar, which the customer app's search uses straight away. Pick an earliest slot close to now if you want to try starting a visit without waiting.

**Joining.** Sign in with a new number (say `9000000123`). The app asks for an application: name, how customers
see you described, years of experience, languages, the area you work in, and your days, hours and prices. After
**Send application** it shows that the application is under review and checks again every 30 seconds. Approve it
in the admin portal (**Professionals → Applied**) and the app opens the jobs by itself. A rejected application
shows the reviewer's reason and can be fixed and sent again.

**Earnings** is a statement: what is ready to withdraw, what this week or month earned, and every visit (with
the commission and any tip), late-cancellation fee and payout. **Withdraw to UPI** sends from ₹100 up to
everything that's ready (or all of it, if less). It is simulated: no money moves.

**Account → Delete account** says what has to happen first (visits still to come, earnings not withdrawn) and
what is removed and kept, then asks for the word DELETE.

## The admin portal

The admin portal is a Compose Multiplatform web app (`admin/`, Kotlin/Wasm) built from the same design system
and `core` as the apps. The maid-booking server serves it at `/admin/` and its API under `/api/v1/admin`, which
always needs an admin's token, whatever `auth.enforce` says.

1. Run `./gradlew runAdmin` (or `scripts/run-admin.sh`). It builds the portal, then starts the server in its `dev`
   profile with `--admin.portal-dir` pointing at the build. Set `MAID_BOOKING_DIR` if the server isn't in `../maid-booking`.
2. Open http://localhost:8080/admin/ in Chrome, Edge, Firefox or Safari 18 or newer (WebAssembly GC is required).
3. Sign in as the demo admin `9000000099` with the code **123456**.

| Page | What you can do |
|---|---|
| Dashboard | Applications waiting for review, today's visits by state, money collected and refunded, what customers hold in Money |
| Professionals | Search and filter by status. Approve or reject an application, edit a profile, suspend (out of search and signed out) or reinstate, delete (refused while jobs are still to come). **Devices** as for customers, once they have signed in |
| Customers | Search by name, number or email. Edit, suspend or reactivate, add or take off Money (cash or bonus) with a note the customer sees, delete. **Devices**: the phones signed in, with app, OS and last use; sign one out |
| Bookings | Filter by day and status. Move a booking to another free professional who offers the service, cancel with the refund to the card or UPI or to Money, add notes for the team. The visit's before and after photos, each with what the server stamped on it: when, where the phone said it was (marked when simulated or away from the address) and which phone |
| Support | Reports about visits, settled in one step, with the visit's photos and their stamps beside the report |
| Activity | Every change by anyone, newest first. Nothing in it can be edited |

Reject, suspend, delete, cancel and move all need a reason, which goes in the activity log. The seed data has two
applicants waiting: Nisha Thomas (`9000000010`) and Deepa Kulkarni (`9000000011`).

## Security

What the apps keep on the phone, and how release builds are locked down. The server's side is in
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#security-model-server).

- **Sign-in tokens are kept in the platform's secure storage** (`SecretStore` in `core/storage`), apart from ordinary
  settings (`KeyValueStore`: SharedPreferences, NSUserDefaults).
  - Android (`AndroidSecretStore`): each value is sealed with AES-256-GCM under a key in the Android Keystore, which
    the app can use but never read, and kept in its own private file, `maid_on_demand_secrets.xml`. It doesn't use
    androidx.security-crypto, which is deprecated; the same scheme is a page of code.
  - iOS (`IosSecretStore`): a Keychain generic password, readable after the first unlock, on this device only. The
    Keychain needs a signed app, so `scripts/run-ios.sh` signs simulator builds to run locally (no team needed).
  - What is secret: the customer app's session (its token, with the customer id and number) and the partner app's
    token. Everything else stays a setting: the address, cart, developer menu, update choices, the partner's number
    and id, the simulated push token, and the built-in backend's data (debug builds only).
  - **Update:** on its first start, a version with secure storage moves a token an older version left in the settings
    into secure storage and deletes it from the settings, so nobody is signed out by the update.
  - **Reinstall:** the iOS Keychain outlives the app, so a fresh install (no mark in the settings yet) empties secure
    storage first: a reinstall never finds the last user's sign-in.
  - The admin portal keeps its token in the browser tab's `sessionStorage`, gone when the tab closes.
- **Backups:** `android:allowBackup="false"`, and `data_extraction_rules.xml` keeps every file out of cloud backups and
  device-to-device transfers on Android 12 and later (`allowBackup` alone doesn't stop transfers). Keychain items are
  `ThisDeviceOnly`, so they don't move to another iPhone either.
- **Release builds are shrunk and obfuscated** (R8, `isMinifyEnabled` and `isShrinkResources`). The libraries bring
  their own keep rules; `core/consumer-rules.pro` adds what they miss. Keep the mapping file
  (`build/outputs/mapping/release/mapping.txt`) of every release, to read its crash reports.
- **Plain HTTP only in debug builds, and only to the developer's computer.**
  - Android: the release `network_security_config.xml` allows HTTPS only and trusts only the system's certificate
    authorities. The debug one (`src/debug/res/xml`) also allows plain HTTP to `10.0.2.2`, `localhost` and
    `127.0.0.1`: the emulator, or a phone after `adb reverse tcp:8080 tcp:8080`. A computer's LAN address over plain
    HTTP is refused in debug builds too.
  - iOS: `Info.plist` goes through the C preprocessor, and only the Debug configuration defines `LOCAL_SERVER`
    (`Configuration/Config.xcconfig`), which adds `NSAllowsLocalNetworking`. A Release build has no App Transport
    Security exception.
  - A release build refuses to start without an `https://` server address (`ServerAddress`), and has no developer
    menu or server switch.
- **No certificate pinning yet.** It is left for when the production server and its certificates are settled:
  pinning the wrong key locks every installed app out. Add it then in `network_security_config.xml` (`<pin-set>`, with
  a backup pin and an expiry) and for iOS in `NSPinnedDomains`.
- **Nothing logs tokens or personal data:** the apps have no logging and no Ktor `Logging` plugin.

## Assumptions

- **Place:** any address in India. The pincode (or the phone's location) picks one of 30 cities; customers see
  every professional in that city, those living in their area first. Saved addresses: up to 10 per account.
- **Time:** every time is in IST (`Asia/Kolkata`) whatever the device zone.
  An injected `AppClock` is the only source of "now".
- **Visits:** 60 minutes when you choose a professional; 30 to 120 minutes from the cart, by the tasks in it.
- **Slots:** visits start on the hour from 7 AM, and the last one ends at 9 PM. A slot must start at least
  30 minutes from now (travel time). Bookings are open for today plus the next 6 days.
- **Holds:** booking is two steps. First the slot is held for 10 minutes (`PENDING_PAYMENT`), then paid.
  An unpaid hold expires and frees the slot. A hold with a bank-pending payment is kept until the bank answers.
- **Price:** the professional's rate for the service, plus a ₹20 surcharge for weekend mornings (Sat and Sun,
  8–11 AM) and an optional tip. GST (5%) is included, never added. Checkout shows the backend's quote line by line.
- **Cancellation:** allowed any time before the visit starts. A paid booking gets everything back 24 hours or
  more ahead, half from 2 hours ahead, then nothing; the tip always comes back (simulated, both backends). The
  cancel sheet shows the backend's exact refund first. An unpaid hold is just released. Started, finished,
  cancelled and expired bookings can't be cancelled.
- **Sign-in:** mobile number, then a 6-digit code (in the server's `dev` profile, always 123456). The
  server's account id is the identity; the token is sent with every call.
- **Payments:** simulated, with no SDK. Paying by card or UPI (from the cart or from review and pay) opens a demo
  page; Money pays straight away. "Payment outcome unknown" settles as a success after about 8 s.
  - **Card:** number, expiry, security code and name, with a drawn card that fills in as you type. Only the
    test cards are accepted: **4242 4242 4242 4242** goes through and **4000 0000 0000 0002** is declined (any
    future expiry, any 3-digit code; **Use** fills them in). Any other number is refused and cleared at once;
    it is never saved, logged or sent. Only the test card's token (`tok_visa_4242`, `tok_decline`) goes to the
    backend, which already refuses raw card numbers. **Scan card** is simulated: no camera, it reads the drawn
    test card after a moment.
  - **UPI:** **Pay with a UPI app**, or a UPI ID (only the demo ID `maidondemand.demo@okbank` is accepted). The
    page then waits with a 5-minute countdown, "Approve the request in your UPI app", and the demo approves it
    after about 6 s; only then is the slot held and paid. **Cancel request** sends nothing. There is no UPI PIN
    anywhere in the app.

## Done

- The brief's journey: sign-in by code → **Choose your professional** (search with area, service, date, time of
  day, minimum rating, maximum price) → results (price, rating, earliest matching time) → profile (details and open
  times) → **Review and pay** (name, mobile, address, UPI or card, the bill) → confirmation with a booking
  reference → My Bookings (upcoming and previous) → detail → cancel.
- The cart journey: Home → service page (**Add**) → **Schedule for later** page (day, part of the day, time) →
  cart (tip, contact and address, pay with, bill, cancellation policy) → confirmation.
- A built-in backend (`builtin/`), the default, so the app runs with no server; the maid-booking server is one
  switch away.
- Live tracking: the customer sees the professional's journey (accepted, on the way with a live OpenStreetMap map,
  arrived, started) on Home and on the booking.
- Pull to refresh on every list and detail page, shimmer skeletons while loading, and sideways page transitions
  that follow Android's predictive back gesture.
- Reliability:
  - double-tap protection and idempotency keys for hold, pay and cancel;
  - slot conflict;
  - timeout, decline and unknown outcome handled separately;
  - retry with exponential backoff and jitter on transient errors only;
  - status polling for unknown outcomes;
  - process death, rotation and state restoration via `SavedStateHandle`;
  - offline banner with auto-reload;
  - empty states;
  - validation on both client and server;
  - cancel rules.
- One Compose UI, ViewModels, domain and data layer shared across Android and iOS. Platform code is a
  key-value store (SharedPreferences / NSUserDefaults), the HTTP engine (OkHttp / NSURLSession) and the
  two entry points.
- A switchable backend: built in, or a Ktor client for the maid-booking server, chosen in the developer menu.
- Prices from the backend's rules: weekend-morning surcharges on the slot chips, a tip at checkout, the bill
  as quoted (lines, total, GST inside, arrival time, refund deadlines) and the refund previewed before
  cancelling. Amounts are shown to the paisa, exactly as charged.
- Money, an in-app balance (the **Money** tab): add money with UPI or card (simulated) with a 5% bonus from
  ₹250, pay for a visit from it, get refunds into it (always for Money payments, by choice for card and UPI),
  invite friends with a code, and see every movement.
- The partner app: sign-up with an application and its review status, jobs inbox with a new-request badge,
  accept and decline, a visit screen with directions and call, start with the customer's code, complete,
  availability, an earnings statement with withdrawals (simulated), and deleting the account.
- The admin portal: dashboard, professionals (review, edit, suspend, delete), customers (edit, suspend,
  Money adjustments, delete), bookings (move, cancel, notes) and the activity log.
- A shared design system (`designsystem/`): tokens, flat surfaces and drawn illustrations, every component
  the apps and the portal use (including the portal's side navigation, tables and form sheets), the moving
  login, and an in-app catalogue (**Account → Design system**).
- 516 unit tests (core 237, built-in backend 31, customer app 119, partner app 81, admin portal 48; see
  [docs/DESIGN_FULL.md](docs/DESIGN_FULL.md#tests)), with a coverage report (`./gradlew koverHtmlReport`). They run on the
  JVM, and all but the portal's and the journey UI tests on the iOS simulator. One more JVM test runs the whole journey
  against a live server when `MAID_BOOKING_URL` is set. The server has 541 tests of its own.
- Journey UI tests: the real screens driven on the desktop JVM, no device, in `./gradlew unitTests`. The customer
  signs in, adds a task, pays with the test card and sees "You're booked" with a start code; the decline card shows
  why and books nothing. The professional accepts a paid visit, goes, arrives, has a wrong start code refused and
  starts with the right one.
- App icons for both apps, drawn from one script (`scripts/app_icons.py`): Android adaptive icons with a themed
  (monochrome) layer, and the iOS icon.

## Left out

- Real SMS delivery for sign-in codes and a real payment SDK. Pushes are written for FCM and APNs but go to the
  server's log until their credentials are set (server README, *Push notifications*).
- Localisation (English only), an accessibility audit beyond semantic roles and content descriptions, dark theme,
  tablet layouts.
- Instrumented (on-device) and screenshot tests. The journey UI tests run the screens on the desktop JVM; the flows
  were also checked by hand on the devices below.
- On the built-in backend: weekly repeat visits, moving a visit, asking for more time, and the choice after a visit
  we couldn't serve. They need the server, and the app says so.
- A step-by-step Git history: Git was set up once the work was done, so the history has one commit per part of the
  project rather than one per change.

## Tested on

| Device | System | What |
|---|---|---|
| Samsung Galaxy S23 (SM-S911B) | Android 17 | Customer app, on the server and on the built-in backend |
| Android emulator (Medium Phone) | Android 16 (API 36) | Customer and partner apps |
| iPhone 17 simulator | iOS 26.4 | Customer and partner apps |
| Chrome | macOS | Admin portal |

## Known issues

- **iOS doesn't restore the screen after the app is killed.** On Android, a checkout survives process death
  and resumes. On iOS, Compose's saved state isn't kept across launches, so the app reopens at Home.
  Money stays safe because the server keeps the booking and payment: My Bookings shows it as
  "Confirming payment", then "Confirmed".
- **System back during payment is allowed on Android.** The top-bar back arrow is hidden while paying,
  but the system back gesture still leaves the screen. Server work isn't cancelled, so the booking
  completes or the hold expires; it shows up in My Bookings.
- **Developer menu:** with "Payment declined" set to **Next call**, if a payment's response is lost and the app is
  then killed, the retry after restart sends a different simulated instrument (the choice is kept in memory)
  and gets "This request conflicts with an earlier one". The server still charged at most once.
- Restart the server (in memory) to clear its bookings; the developer menu only resets the simulations.
- **A photo can be lost if Android closes the partner app while the camera is open** (low memory): the reopened app
  doesn't know a photo was asked for, so nothing is sent. The professional taps **Take photo** again; nothing
  half-done reaches the server.
- **Visit photo links last minutes.** A visit page left open for long can show grey frames; pull it down to load
  fresh links.
- **Glass on older Android:** below Android 13 the sign-in panel's glass falls back to a frosted blur.
- No login video ships with the apps. Drop a clip at `composeResources/files/login_background.mp4`
  (see the **Motion** row in [docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md)); until then the drawn bubble scene plays.
- Xcode warns that the "Compile Kotlin Framework" build phase runs on every build (inherited from the
  JetBrains template).
- On an emulator with 2 GB of memory and other apps open, Android can report "Maid on Demand isn't responding"
  on the first launch after an install, while it is short of memory. Give the emulator more memory or close other
  apps; it doesn't happen on phones.
- Some launchers shorten the customer app's name under its icon to "Maid on De…".
- On a nearly full emulator, `installDebug` can fail with `INSTALL_FAILED_INSUFFICIENT_STORAGE`. Free some
  space (or wipe the emulator) and run `./gradlew runAndroid` again.

## Project layout

```
core/               Kotlin Multiplatform, no UI: models, rules, HTTP client (core/http),
                    repositories, checkout state machine, partner API (core/partner), admin API (core/admin),
                    device headers and the attestation seam (core/device)
builtin/            The built-in backend: the server's rules, words and photos, in the app process
testing/            Test doubles for the apps' tests (the built-in backend's parts under their old names)
designsystem/       Compose Multiplatform: tokens, glass, components, login motion, component catalogue
admin/              Admin portal: pages, state holders, navigation; Kotlin/Wasm entry point (wasmJsMain)
shared/             Customer app UI, ViewModels, navigation, DI (AppGraph); iOS framework "Shared"
partner/            Partner app UI, ViewModels, navigation, DI (PartnerGraph); iOS framework "Partner"
androidApp/         Customer app: Application + Activity
partnerAndroidApp/  Partner app: Application + Activity
iosApp/             Customer app: SwiftUI shell hosting the Compose view controller
partnerIosApp/      Partner app: the same for "Partner"
docs/               PRD.md, DESIGN_SYSTEM.md, DESIGN_FULL.md (long design notes), DEVICE_DATA.md (privacy
                    note on device details), screenshots
scripts/            run-ios.sh, run-admin.sh, app_icons.py (both apps' icons)
```

See [DESIGN.md](DESIGN.md) for architecture and the production plan, and [AI_USAGE.md](AI_USAGE.md)
for how AI tools were used.
