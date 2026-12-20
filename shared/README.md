# Maid on Demand (the customer app)

The app a household uses to get help at home anywhere in India. They add their address (typed, or found with the
phone's location and confirmed on a map), add cleaning, kitchen or laundry tasks to one visit or choose a
professional, pick a time, pay (simulated UPI, card or the in-app Money balance), follow the professional to the
door, give them the start code, and see before and after photos of the visit.

| | |
|---|---|
| Platforms | Android 8.0+ (API 26), iOS 15.3+ |
| Talks to | the maid-booking server, or a backend built into the app (the default for a fresh build: no server needed) |
| Code | `shared/` (screens, view models, navigation), `androidApp/`, `iosApp/`; with `core/`, `builtin/` and `designsystem/` |

## Run it in 5 minutes

You need JDK 17 and the Android SDK (or Xcode 26+ on a Mac). No accounts, keys or configuration.

```bash
./gradlew runAndroid   # builds, installs and opens it on the running emulator or a connected phone
./gradlew runIos       # builds and opens it on an iPhone simulator
```

Sign in with any Indian mobile number (10 digits starting 6 to 9) and the code **123456**. A fresh build runs on the
built-in backend, so this works with no server. To use the server instead, start it
(`cd ../maid-booking && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`) and switch **Developer menu →
Backend → Server**, or build with `-Pmaid.backend=server`.

## App flow

Recorded on an iPhone simulator by `maestro/run-walkthrough.sh`, against the server, with the partner app on an
Android emulator taking the same booking. The screenshots are in
[docs/walkthrough/customer-ios](../docs/walkthrough/customer-ios).

**1. Sign in.** The code is sent by itself on the 10th digit, and checked on the 6th.

| Sign in | Code sent | Home, no address yet |
|---|---|---|
| ![](../docs/walkthrough/customer-ios/01-sign-in.png) | ![](../docs/walkthrough/customer-ios/02-code-sent.png) | ![](../docs/walkthrough/customer-ios/03-home.png) |

**2. Add the address.** The phone's location opens the map there; the pin is confirmed, then the flat number added.

| Where do you need help | Confirm on the map | Address details | Home with the address |
|---|---|---|---|
| ![](../docs/walkthrough/customer-ios/04-where-do-you-need-help.png) | ![](../docs/walkthrough/customer-ios/05-confirm-on-map.png) | ![](../docs/walkthrough/customer-ios/06-address-details.png) | ![](../docs/walkthrough/customer-ios/07-home-with-address.png) |

**3. Book and pay.** Two tasks in one visit, scheduled for tomorrow at 9 am, paid with the demo UPI ID. The server
prices the cart on every change; the slot is held, then paid, then the best-rated free professional is asked.

| Service added | Cart | Pick a slot | Cart, scheduled |
|---|---|---|---|
| ![](../docs/walkthrough/customer-ios/08-service-added.png) | ![](../docs/walkthrough/customer-ios/09-cart.png) | ![](../docs/walkthrough/customer-ios/10-pick-a-slot.png) | ![](../docs/walkthrough/customer-ios/11-cart-scheduled.png) |

| Pay by UPI | Request sent | Booked, with the start code |
|---|---|---|
| ![](../docs/walkthrough/customer-ios/12-pay-by-upi.png) | ![](../docs/walkthrough/customer-ios/13-upi-request-sent.png) | ![](../docs/walkthrough/customer-ios/14-booked-with-start-code.png) |

**4. Follow the visit.** When the professional accepts and sets off, Home and the booking show where they are.

| On the way | Details |
|---|---|
| ![](../docs/walkthrough/customer-ios/15-professional-on-the-way.png) | ![](../docs/walkthrough/customer-ios/16-on-the-way-details.png) |

**5. After the visit.** The booking keeps the before and after photos, each stamped by the server with when, where
and which phone; then the customer rates the visit.

| Visit complete | My bookings | Visit photos | A photo, stamped | Rate |
|---|---|---|---|---|
| ![](../docs/walkthrough/customer-ios/17-visit-complete.png) | ![](../docs/walkthrough/customer-ios/18-my-bookings.png) | ![](../docs/walkthrough/customer-ios/19-visit-photos.png) | ![](../docs/walkthrough/customer-ios/20-photo-with-watermark.png) | ![](../docs/walkthrough/customer-ios/21-rate-the-visit.png) |

Also in the app, not in the recording: **Choose your professional** (search by area, service, date, rating and
price, then a profile and **Review and pay**), paying by card with the test cards, weekly repeats, moving a visit,
asking for more time, cancelling with the refund shown first, Money (add, pay, refunds, invites), gift cards,
reports about a visit, favourites, deleting the account, and the developer menu that makes the backend fail on
purpose.

## Video

The flow above in 1 min 12 s: sign in, add the address, book and pay, follow the visit, then the photos and the
rating. Trimmed from the ten stage recordings of `maestro/run-walkthrough.sh`: waits and still screens are cut short, every
action is kept at its real speed, and a band above the phone names each step.

<!-- customer-walkthrough.mp4 -->
https://github.com/user-attachments/assets/7aad9086-c3a4-4566-8f23-d2baa4b6d2a3

## Architecture

```mermaid
flowchart LR
  subgraph Phone["Customer app (one Kotlin codebase)"]
    UI["Screens<br/>(Compose Multiplatform)"] --> VM["View models<br/>(StateFlow, SavedStateHandle)"]
    VM --> Repo["Repositories and checkout<br/>(core)"]
    Repo --> Backend{"Backend"}
    Backend --> Http["HTTP client<br/>(Ktor)"]
    Backend --> Built["Built-in backend<br/>(builtin, in the app)"]
  end
  Http -->|"HTTPS, Bearer token,<br/>Idempotency-Key, X-Client-*"| S[("maid-booking server")]
```

- **One codebase, two platforms.** Every screen, view model and rule is common Kotlin in `shared/` and `core/`. The
  Android and iOS folders only start the app and supply the key-value store, the secure token store, location and
  the HTTP engine.
- **The server drives the words and the shop.** Home, the catalogue and the app's words (`customer.en.json`) come
  from the server (`/app/bootstrap`, `/app/home`, `/catalogue`), so most changes need no app release.
- **Two backends behind one interface.** The built-in backend follows the server's rules (holds, idempotency,
  prices, refunds) so the app runs with no server, and the developer menu makes it fail on purpose: timeouts, 500s,
  declined or pending payments, slot conflicts, offline. A contract test runs the same scenarios against both.
- **Money safety.** Checkout is a state machine (`CheckoutEngine`): hold, then pay, each with its own idempotency
  key; an unknown outcome is polled, never paid again. See [DESIGN.md](../DESIGN.md), Part A.

## Tech stack

| Layer | Choice | Why |
|---|---|---|
| Language | Kotlin 2.5 (Multiplatform) | One codebase for Android and iOS |
| UI | Compose Multiplatform 1.13, Material 3 | The same UI on both platforms and the shared design system |
| State | AndroidX lifecycle view models, `StateFlow`, `SavedStateHandle` | Survives rotation and process death on Android |
| Navigation | AndroidX Navigation (Compose) 2.10 | Type-safe routes, predictive back |
| Network | Ktor 3.6 (OkHttp, Darwin), kotlinx.serialization | One client for both platforms |
| Images | Coil 3 | The server's photos, cached |
| Maps | OpenStreetMap tiles (testing only) | No API key; a production build needs a paid tile provider |
| Secrets | Android Keystore, iOS Keychain (`SecretStore`) | The sign-in token never sits in plain preferences |
| Coverage | Kover | `./gradlew koverHtmlReport` |

## Decisions and trade-offs

- **A backend inside the app.** A reviewer can run the app with no server, and every failure can be produced on
  demand. The cost is keeping two backends in step, which the contract tests (`BackendContract`) do.
- **Server-driven words and screens** for the customer app only: a word change doesn't need a release. The partner
  app and the portal keep English in the code.
- **Bottom sheets, never dialogs**, and every piece of UI is a design-system component with a catalogue entry
  (**Account → Design system** in a debug build).
- **Payments are simulated** on purpose: only test tokens (`tok_visa_4242`, `tok_decline`) and the demo UPI ID
  `maidondemand.demo@okbank` are accepted; a real card number is refused and never stored, logged or sent.

## Tests

119 tests in `shared` (view models, journeys), on top of `core` (237: HTTP contract, checkout money safety, pricing)
and the built-in backend (31). Journey UI tests drive the real screens on the JVM, no device: sign in, add a task,
pay with the test card, see "You're booked"; a declined card books nothing.

```bash
./gradlew unitTests                                   # every app test on the JVM (all modules)
./gradlew :shared:jvmTest --tests '*JourneyTest*'     # the journeys only
./gradlew :core:iosSimulatorArm64Test :shared:iosSimulatorArm64Test   # the same on iOS
```

The flow above is also an end-to-end test on a simulator: `maestro/run-walkthrough.sh` fails at the first step that
doesn't behave.

## Known limits

- Payments, SMS and pushes are simulated (pushes go to the server's log until FCM and APNs credentials are added).
- OpenStreetMap's free tiles are for testing only.
- iOS reopens at Home after the app is killed mid-checkout (money stays safe: the booking shows as "Confirming
  payment", then "Confirmed").
- English only; no dark theme or tablet layouts.
- A customer can't set their own name yet: the professional sees "Customer" until support sets it in the admin
  portal. The walkthrough names its new customer that way (`CUSTOMER_NAME` in `maestro/run-walkthrough.sh`).
- The built-in backend can't do weekly repeats, moving a visit, more time or the choice after a visit we couldn't
  serve; the app says so and they work on the server.

## How it was built

In stages, each ending with every test passing and the app checked on a phone and a simulator: the design system and
the brief's journey first (sign in, search, profile, pay, bookings, cancel), then the built-in backend, the redesign
with the cart and server-driven Home, Money, pan-India addresses, tracking, support and refunds, and last the
security work (device details, secure token storage, release hardening). How AI tools were used is in
[AI_USAGE.md](../AI_USAGE.md).

## Reference

- [The main README](../README.md): every project, the developer menu, payments, security, known issues.
- [DESIGN.md](../DESIGN.md): architecture, state machines, trade-offs, the production plan.
- [docs/SERVER_DRIVEN_API.md](../docs/SERVER_DRIVEN_API.md): the server-driven screens and their JSON.
- [docs/DESIGN_SYSTEM.md](../docs/DESIGN_SYSTEM.md) and [docs/PAN_INDIA.md](../docs/PAN_INDIA.md).
