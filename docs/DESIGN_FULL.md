# Maid on Demand: design (full version)

The long design notes, kept for depth: per-module detail, every test file, the partner app and the design system.
[DESIGN.md](../DESIGN.md) at the project root is the five-page summary the brief asks for, and is current where the
two differ. Since these notes were written, the customer app gained a built-in backend (`:builtin`, the default for
a fresh debug build) and the "Choose your professional" path (search, results, profile, review and pay).

## Part A: the app as built

### Architecture

Everything except two entry points, a key-value store and the HTTP engine is common Kotlin.

```mermaid
flowchart TB
  subgraph Platform["Platform (about 40 lines each)"]
    A["androidApp: Application + Activity<br/>SharedPreferences store"]
    I["iosApp: SwiftUI shell<br/>NSUserDefaults store"]
  end
  subgraph Shared["shared: Compose Multiplatform"]
    N["NavHost with type-safe routes"] --> S["Screens"]
    S --> VM["ViewModels + SavedStateHandle"]
    G["AppGraph (manual DI)<br/>developerTools: debug builds only"]
  end
  subgraph Core["core: Kotlin Multiplatform, no UI"]
    CE["CheckoutEngine<br/>(payment state machine)"]
    R["Repositories<br/>Session, Places, Booking, Wallet + RetryPolicy"]
    API["MaidApi / StoreApi (interfaces)"]
    HA["HttpMaidApi: Ktor, DTO mapping,<br/>errors by status, code and field"]
    IN["input/Validation: instant form checks"]
    NW["SimulatedNetwork: developer menu only"]
    CLK["AppClock (IST)"]
  end
  subgraph Testing["testing: test source sets only"]
    FS["FakeServer + FakeMaidApi<br/>copies of the server's rules"]
  end
  MB[("maid-booking<br/>Spring Boot, /api/v1<br/>rules, words, photos")]
  A --> G
  I --> G
  VM --> CE --> R --> API
  API -.implemented by.-> HA
  HA --> NW
  HA -- "HTTP + Bearer token + Idempotency-Key" --> MB
  VM --> IN
  FS -.implements in tests.-> API
```

- **The server decides.** Prices, refunds, slots, the wallet, whether a booking can be cancelled, and the words
  and photos on screen all come from the server. The app checks a form before sending it (`core/input`) only for
  instant feedback; the server's answer is the gate. Repositories add retry; `CheckoutEngine` adds the
  money-safety rules; ViewModels add forms and persistence.
- **One contract, mapped by code.** `HttpMaidApi` turns every server answer into an `ApiError` by HTTP status,
  the problem's `code` and its field names (`ServerErrors`), never by message text, so the server can reword or
  translate a message without breaking a client. Money that was charged or refunded is kept to the paisa.
- **The built-in backend.** `BuiltInServer` and `BuiltInMaidApi` (formerly `FakeServer` and `FakeMaidApi` in
  `:testing`, which still offers those names to tests) live in `:builtin`, which ships in the customer app so it runs
  with no server. `BuiltInServer` splits like a real stack: one `Mutex`
  around every operation, idempotency records, lazy hold expiry. With `SimulatedNetwork` it can drop the request
  (offline, 500) or **the response after the server has done the work** (timeout).
- **Developer tools.** In a debug build the developer menu wraps real requests in `SimulatedNetwork` (latency,
  offline, 500s, lost responses) and stages what the server can't produce on its own: a slot conflict books the
  slot as `someone-else` first; a decline pays with an instrument the mock gateway refuses. A release build
  (`developerTools` false) has none of this: no added delay, no failures, no server switch, no catalogue.
- **Time.** `AppClock` is injected everywhere (`SystemIstClock` in the app, a clock driven by the
  coroutine test scheduler in tests). All dates and slot boundaries are computed in `Asia/Kolkata`.
  Device zone never enters. This was checked by switching the emulator to New York: screens still show
  IST times and IST "today".
- **expect/actual.** `defaultHttpEngine()` (OkHttp on Android and the JVM, Darwin on iOS), and in the
  design system the platform views: the login video (ExoPlayer / AVPlayer) and the status-bar icon
  colour. The other platform type, `KeyValueStore`, is an interface with an Android and an iOS
  implementation passed in at startup, along with the platform's default server address.

### State and navigation

```mermaid
flowchart LR
  SignIn --> Home --> Service["Service page"] --> Schedule["Schedule sheet"] --> Checkout["Cart"] --> Confirmation
  Service -->|See all professionals| Results --> Profile --> Checkout
  Tabs["Tab bar: Home, Bookings, Money"] --> Home
  Tabs --> MyBookings --> BookingDetail
  Tabs --> Money
  Home -->|avatar| Account["Profile"] --> DevTools
  Account --> DesignSystem
  Confirmation -->|View my bookings| MyBookings
  Checkout -.->|Change, or slot taken| Service
```

- **Routes.** `@Serializable` route classes carry only strings and longs (a search query travels as
  JSON), so the back stack restores after process death.
- **ViewModels** expose one `StateFlow` each; screens are stateless renderers.
- **What survives process death** (`SavedStateHandle`): the search form, the selected date and slot,
  the checkout form, the `CheckoutSnapshot` (both idempotency keys, step, booking id, method, attempt,
  failure), and a pending cancel's key.
- **What survives restarts** (`KeyValueStore`): session, simulation settings, and the fake server's
  database.
- **Configuration changes** are free: ViewModels outlive the Activity, and the object graph lives in
  `Application`.

### Booking and payment (client state machine)

```mermaid
stateDiagram-v2
  [*] --> READY
  READY --> HOLDING_SLOT: Pay (key B)
  HOLDING_SLOT --> PAYING: hold created
  HOLDING_SLOT --> FAILED: slot taken / invalid / offline / not reached
  PAYING --> CONFIRMED: succeeded
  PAYING --> FAILED: declined (new key P)
  PAYING --> CONFIRMING: bank pending, or no answer after retries
  CONFIRMING --> CONFIRMED: status = CONFIRMED
  CONFIRMING --> FAILED: not charged / declined / expired
  CONFIRMING --> FAILED: still unknown after ~30 s (PAYMENT_UNKNOWN: no Pay, only Check status)
  FAILED --> HOLDING_SLOT: retry if allowed (same key B)
  FAILED --> PAYING: retry if allowed (same or new key P)
```

The server side is simpler: `PENDING_PAYMENT → CONFIRMED → CANCELLED`, `PENDING_PAYMENT → CANCELLED | EXPIRED`
(`BookingTransitions`; illegal moves throw).

### Payment sequence, including failure paths

```mermaid
sequenceDiagram
  autonumber
  participant U as Customer
  participant E as CheckoutEngine
  participant R as BookingRepository (retry)
  participant S as FakeServer
  U->>E: Pay (second tap ignored: step already HOLDING_SLOT)
  E->>R: createBooking(details, key B)
  R->>S: hold slot [B]
  alt slot taken
    S-->>E: SlotUnavailable → FAILED(SLOT_TAKEN), "Pick another time"
  else held
    S-->>E: booking PENDING_PAYMENT (hold 10 min)
  end
  E->>R: pay(bookingId, UPI, key P)
  R->>S: charge [P]
  alt declined
    S-->>E: PaymentDeclined → FAILED, new key P′, "not charged, try again"
  else 500 or response lost (timeout)
    S--xR: no answer
    R->>S: same request [P] after 0.5 s, 1 s (backoff + jitter)
    S-->>R: replay of the first result (no second charge)
  else bank pending
    S-->>E: payment PENDING → CONFIRMING
    loop every 1–8 s, about 30 s in total, waiting while offline
      E->>S: GET booking
    end
    S-->>E: CONFIRMED → confirmation screen
    Note over E: Still unknown → PAYMENT_UNKNOWN: Pay disabled, "Check status" only
  end
  Note over E,S: Process death in PAYING or CONFIRMING: the restored engine checks status first.<br/>payment == null → NOT_CHARGED, safe to pay again with the same key P.
```

### Edge cases

| Handled | How |
|---|---|
| Double tap on Pay | Step changes synchronously before the coroutine starts; `pay()` is ignored while busy |
| Retry after a lost response | One key per logical write, reused on every retry and after process death; the server replays the first result; same key with a different body → `IdempotencyMismatch` |
| Two customers, one slot | Server `Mutex`; a test races 50 holds on one slot and exactly 1 wins |
| Slot taken mid-checkout / time slipped past | `SLOT_TAKEN` / `SLOT_INVALID`; the profile refreshes on return and drops the stale selection with a notice |
| Timeout vs declined vs unknown | Separate outcomes: retry with the same key / new key and "not charged" / poll, never re-pay |
| Hold expiry | 10 min, lazily expired on every server read; paying an expired hold → `HOLD_EXPIRED` |
| Process death, rotation | See above; tested by rebuilding a ViewModel from the saved handle, and by hand with `am kill` |
| Offline, empty results | Offline banner and states; reload on reconnect; "No one is free" with a way back |
| Invalid input | Mobile, name, blank address, past or too-far date, off-hour slot: checked in the UI and again on the server |
| Cancel twice / after start | `CancellationPolicy`; idempotent cancel key, kept across process death so a lost response can't turn into "already cancelled" |

**Deferred:** time-of-check races between the device clock and server time (the fake shares one clock);
holds that outlive app uninstall; partial refunds; rescheduling; customers with several devices editing
the same booking.

### Trade-offs

1. **Two-step hold-then-pay instead of one atomic "book and pay".** It costs an extra round trip and the
   hold-expiry logic. In return, a slot is guaranteed before money moves, and the two failures stay
   distinct: "slot gone, nothing charged" and "charged, slot safe".
2. **Poll for unknown outcomes instead of trusting the client.** Slower UX on bank delays (up to about
   30 s, then a manual check), but it never double-charges and never claims success it hasn't seen.
3. **Manual DI and a single `AppGraph` instead of Koin or Hilt.** About 40 lines, compile-time checked,
   and identical on both platforms; it gets worse as the graph grows.
4. **The fake server lives in the app process and shares its store.** It's simple to run and lets data
   survive restarts. The cost: "server" state is per device, and server time equals device time.
5. **JSON strings in `SavedStateHandle` and routes** instead of Parcelable or `NavType` work: portable to
   iOS, easy to version, with a small encode/decode cost.
6. **Sign-in by SMS code, on whichever backend is chosen.** Both apps share one number-then-code flow
   (`CodeSignIn` in `core/ui`, `SignInCodeEntry` in the design system). Against the server the app keeps
   the server's token and sends it on every call; the server checks ownership, and a 401 signs the app out
   (`SessionRepository.signedIn`, `HttpPartnerApi.onSessionEnded`). The server always requires sign-in; the
   client still checks that a booking it receives is the signed-in customer's, as a second line of defence.
7. **The backend prices; the app shows the quote.** Checkout asks for a quote (`MaidApi.quote`) and shows its
   lines as they come, the cancel sheet asks what a cancel would refund (`refundPreview`), and slots carry
   their surcharge. The app never adds up a price itself, so a rule change on the server needs no app
   release. The test fake runs the same numbers from a copy of the server's version-1 rules. Paying
   waits while a new tip is being quoted, so the total charged is always the one on screen.
8. **Money is a ledger, in paise.** The balance is never stored: it is worked out from the entries
   (`WalletBook`, the same rules as the server's `Wallet.of`: bonus lots, soonest-expiring spent first, credits
   before debits within one instant). Amounts are paise because a bonus can be ₹12.50. A top-up keeps one
   idempotency key from the tap to a definite answer, saved across process death, so it is never added twice;
   a decline or refusal frees it. Money is offered at checkout only when it covers the whole bill: it is never
   split with another method.

9. **Pronto's layouts, our identity.** In December 2026 the customer app moved from iOS-style glass to the flat,
   green-headed look of the home-services apps customers already use (Pronto, Snabbit), because the glass looked
   unfamiliar for this kind of app and the owner found it hard to use. We copy layouts, flows and interactions,
   not names, artwork or colours: illustrations are drawn in code and the brand green is our own. The main path
   now leads with "pick a time, get the best professional free then" and keeps choosing a professional as an
   option on the same sheet. Glass stays on the sign-in screen, where it floats over video.

### With more time

- Server time in responses to remove clock skew, and the server as the only source of slot rules (the
  app still checks the 7 AM to 9 PM grid itself for instant feedback).
- Persisting Compose saved state on iOS, so checkout resumes there too.
- Screenshot and UI tests (Paparazzi / Compose UI test) and a CI matrix running JVM and iOS tests.
- Room/SQLDelight cache for My Bookings, and a real `ConnectivityManager` / `NWPathMonitor` monitor.
- Accessibility pass (TalkBack/VoiceOver order, dynamic type), localisation (Kannada, Hindi), dark theme.

### The ecosystem: partner app and design system

```mermaid
flowchart LR
  subgraph Apps
    C["shared: customer app"]
    P["partner: partner app"]
  end
  DS["designsystem: tokens, glass, components, motion"]
  CO["core: models, MaidApi, PartnerApi, formatting"]
  MB[("maid-booking")]
  C --> DS
  P --> DS
  C --> CO
  P --> CO
  CO -- "customer endpoints" --> MB
  CO -- "/partners, /acceptance, /start, /complete, /schedule" --> MB
```

- **Two apps, not one with a mode switch.** Customers and professionals have different identities,
  install sizes, store listings and release cadences, and a household should never see partner
  screens. Both are thin shells over shared modules, so the second app cost a module of screens and
  view models, not a second codebase.
- **One booking record.** The server added a partner decision (pending, accepted, declined), a visit
  status (scheduled, in progress, completed) and a four-digit start code to each booking. Customers
  read the same fields the partner writes, so the two apps can't disagree about a visit. Declining
  refunds in full; starting needs the code and is allowed from 15 minutes before the slot, or earlier once the
  professional has tapped "I've arrived"; payout is
  the price less a 20% commission. Errors map by problem `code` (`WRONG_START_CODE`, `TOO_EARLY`,
  `NOT_ACCEPTED`, ...), like the customer API.
- **The partner app is server-only.** A fake partner backend would only test itself; the customer app
  keeps its fake because it has to run with no setup. Partner view models are tested against a fake
  `PartnerApi`, and the HTTP client against canned server JSON.
- **New requests by polling** every 15 seconds while the inbox is open. Push needs accounts and device
  tokens, which the server doesn't have.
- **Design system as a module.** Both apps depend on `designsystem` and are not allowed to style
  anything themselves (no Material components or raw colours in screens; bottom sheets, never
  dialogs). That rule is what keeps two apps consistent as they grow. See
  [docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md).
- **Liquid glass on both platforms** comes from Haze's glass effect: real refraction where the GPU
  supports runtime shaders (iOS, Android 13+) and a frosted blur below that. Live glass is kept to
  floating chrome (tab bar, action bars, top-bar buttons); cards in scrolling lists are frosted, which
  costs nothing per frame.
- **Login motion** plays a bundled video if one is present, otherwise a bubble scene drawn in code that
  reads the clock only in the draw phase, so it never recomposes.

### Tests

516 unit tests (on 20 December 2026; 190 when this was first written). They run on the JVM (`./gradlew unitTests`); all but the admin portal's also run on
the iOS simulator.
Coroutine tests use virtual time; the clock is tied to the test scheduler, so a "10-minute hold" or
"8-second bank delay" takes no real time.

| Area | File | Examples |
|---|---|---|
| IST slots and availability | `SlotRulesTest` (9) | 7 AM IST = 01:30 UTC; device zone ignored; 30-min lead; days off; past and too-far dates |
| Search filtering | `ProfessionalSearchTest` (5) | locality and service, rating, price, time-of-day, sort order, empty result |
| Booking state machine, cancellation, validation | `BookingRulesTest` (7) | legal transitions only; full refund before start; already cancelled or started |
| Idempotency, concurrency, holds | `FakeServerTest` (12) | 50 concurrent holds → 1; key replay and mismatch; decline replay; pending settles; persistence |
| Network and retry | `NetworkAndRetryTest` (8) | backoff values; no retry on business errors; lost response + same key = one booking |
| Payment flow | `CheckoutEngineTest` (16) | double tap; conflict; decline then retry; lost response charged once; 500s; offline; pending; unknown; restore |
| ViewModel flows | `ViewModelFlowsTest` (22) | sign-in: number validation, wrong then right code; the first day offered; Home's services, prices and remembered area; the schedule sheet picks the top-rated professional free at a time and allows another, shows extra charges on the times they apply to, and moves a restored page to a bookable day; offline auto-retry; checkout process death; a tip quoted, charged and locked, and kept across process death; the cancel sheet's refund; cancel with a lost response |
| HTTP contract | `HttpMaidApiTest` (24) | code sign-in and the token on every call; request shapes and keys against a mock engine; every 400/401/403/404/409 code, 500, bad body and refused connection mapped; staged conflict and decline; quote lines, GST and refund steps; slot surcharges, booking tip and rule version; refund preview only for the owner |
| Money | `WalletTest` (9), `MoneyFlowsTest` (7) | bonus lots and expiry; same-instant credit and debit; bonus-first split; top-up once per key, decline frees the key; paying from Money and a short balance; refunds to Money; referral reward after the friend's visit; the cache never shows another customer's balance; Money screen chips, typed amounts, lost answers and process death; checkout with Money; refund choice when cancelling |
| Prices and refunds | `PricingTest` (7) | weekend-morning surcharge on slots; quote lines with GST inside; tip limit; booking priced with surcharge and tip; refunds step down with notice and keep the tip; the largest surcharge wins |
| Release safety | `AppGraphTest` (2), `PartnerGraphTest` (1) | a release build adds no simulated delay and ignores a saved server address; a debug build keeps its settings |
| Sign-in by code | `CodeSignInTest` (7) | demo code works once; tries count down; 5-minute expiry; 30-second resend; a 401 signs out; the shared number-then-code flow |
| Partner HTTP contract | `HttpPartnerApiTest` (20) | code sign-in, and a new number with no profile; wrong code, suspended, rate limit; token on every call and a 401 ends the session; someone else's job; job and payout mapping; wrong code and "too early" wording; schedule body; invalid schedule never sent; where an application stands; the application body, a problem caught first, already approved; the statement in paise; a withdrawal's key and amount; a refused withdrawal in a sentence; deletion check, confirm word and blocked deletion |
| Partner view models | `PartnerViewModelsTest` (19) | job grouping; 15-minute start window; code sign-in and token saved, a paused number refused; an old tokenless session is signed out; sign-out tells the server; wrong then right code, then complete; availability save and refusal; earnings periods and what each sums; typed rupees; a withdrawal checked then sent once; a lost answer retried with the same key; a new number has no id until approved; an application checked then sent; approval arrives by polling; a rejection shown, fixed and resent; deletion blocked by earnings, then done with the exact word, signing out |
| Admin portal | `AdminModelsTest` (11), `NavigationTest` (4) | approve an applicant; reject, suspend and delete need a reason before anything is sent; a refusal stays in the open sheet; profile edits checked and trimmed; search waits for typing to pause; Money added or taken off with a note; suspend and reactivate; reassign offers other active professionals for the service, same area first; the cancel notice says where the refund went; notes; every page's address round-trips; bad addresses open a safe page; back button; session kept and cleared |
| Journeys through the real screens | `CustomerJourneyTest` (2), `PartnerJourneyTest` (1) | desktop JVM, no device: sign in, add a task, pay with the test card, "You're booked" and the start code; the decline card shows why and books nothing; a professional accepts, goes, arrives, a wrong start code is refused and the right one starts the visit |

`LiveServerSmokeTest` (JVM) runs the journey against a running maid-booking server when
`MAID_BOOKING_URL` is set, and is reported as skipped otherwise; it checks a refund lands in Money to the paisa.
The server has its own suite (`./mvnw test`), including `AccessRulesTest`, which fails the build if any API
handler has no access rule.

---

## Part B: production across five Indian cities

### Assumptions

- **Cities:** Bengaluru, Mumbai, Delhi NCR, Hyderabad and Pune. India uses a single zone (IST), but
  times are still stored in UTC with a city zone for future expansion.
- **Load:** about 5 M registered customers, 500 k monthly actives, roughly 150 k bookings a day,
  peaking at 7–9 AM and 6–8 PM.
- **Supply:** about 50 k professionals.
- **Traffic shape:** reads (search) outnumber writes about 50:1.
- **Target:** 99.9% availability for search, 99.95% for payments.
- **Rule:** no double charge, ever.

### API contract (REST + JSON, versioned `/v1`)

```
POST /v1/auth/otp                {phone}                         → 202
POST /v1/auth/verify             {phone, otp}                    → {accessToken(15 min), refreshToken}
GET  /v1/search?city&locality&service&date&timeOfDay&minRating&maxPrice&cursor
                                                                 → {results[{pro, price, earliestSlot, slotsOpen}], nextCursor}
GET  /v1/professionals/{id}/slots?service&date                   → {slots[{startAt}], price, serverTime}
POST /v1/bookings                Idempotency-Key                 → 201 {booking(PENDING_PAYMENT, holdExpiresAt)} | 409 SLOT_TAKEN
POST /v1/bookings/{id}/payments  Idempotency-Key {method}        → 200 {payment(SUCCEEDED|PENDING), upiIntent?} | 402 DECLINED
GET  /v1/bookings?status&cursor  /  GET /v1/bookings/{id}
POST /v1/bookings/{id}/cancel    Idempotency-Key                 → 200 {booking, refund} | 409 NOT_CANCELLABLE {reason}
```

- Errors use RFC 7807 problem+json, with a machine-readable `code` and a `retryable` flag.
- Every response carries `serverTime`; clients use it for "now" so a wrong device clock can't offer
  expired slots.
- Idempotency keys are kept for 24 hours, keyed by (customer, key) and checked against a request
  fingerprint.
- Deprecation is announced in headers; there's a minimum-supported-app-version endpoint for forced
  upgrades.

### Booking and payment at scale

```mermaid
flowchart LR
  App --> GW["API gateway<br/>auth, rate limits"] --> BS["Booking service"]
  GW --> SS["Search service"]
  SS --> ES[("Search index:<br/>pros by city/locality/service")]
  SS --> AV[("Availability cache<br/>Redis bitmaps per pro/day")]
  BS --> PG[("Postgres, sharded by city<br/>slot table: UNIQUE(pro, start)")]
  BS --> PS["Payment service"] --> PSP["PSP: UPI / cards"]
  PSP -- webhook --> PS
  PG -- outbox/CDC --> K[["Kafka"]] --> AV
  K --> N["Notifications"]
  K --> AN["Analytics"]
```

- **Holds.** A hold is an insert into `slot_reservations` with `UNIQUE(professional_id, start_at)`
  (filtered to active rows). The database is the arbiter, not a lock service, so a race ends in a clean
  409. A TTL sweeper (and lazy checks) expire holds after 10 minutes.
- **Sharding** is by city: bookings never span cities, and peak load is local.
- **Payments.** A PSP order is created with our payment id as the PSP idempotency key. The PSP webhook
  is the source of truth; client confirmations are hints. A reconciliation job queries the PSP for any
  payment PENDING more than 15 minutes.
- **Late successes.** If money arrives after the hold expired and the slot was re-sold, the payment is
  auto-refunded and the customer is offered alternatives.
- **Outbox.** Each state change writes an outbox row in the same transaction; CDC to Kafka updates the
  availability cache, notifications and analytics. Search reads the cache, so a slot shows as taken
  within seconds; booking still re-checks in Postgres.
- **Hot slots.** Search results are cached for about 30 s per (city, locality, service, date). Per-user
  rate limits apply on holds, and there's a cap of 2 concurrent active holds per customer to stop slot
  hoarding.

### Offline and sync

- **Reads:** My Bookings and recent searches go in a local DB (SQLDelight), shown immediately with "as of".
- **Writes stay online-only.** A booking needs a live slot check and a payment, so the app never queues
  a booking offline. It shows "You're offline" instead, as this app does.
- **Cancels** can be queued with their idempotency key and sent on reconnect, with the result shown
  when it lands.
- **Sync:** push (FCM/APNs) for booking changes (professional reassigned, visit started), plus a
  delta endpoint `GET /v1/bookings?updatedSince=` on app open.

### Release, operations and monitoring

- **Release.**
  - CI runs JVM and iOS tests, lint, and screenshot tests.
  - Builds are staged: internal track → 5% → 25% → 100% on Play; TestFlight → phased release on iOS.
  - Remote config flags gate new payment flows and simulator settings (debug builds only).
  - There's a kill switch per payment method.
- **SLOs and alerts.**
  - Hold success rate.
  - Payment success by method and bank.
  - p95 search latency below 300 ms.
  - Count of PENDING payments older than 5 min.
  - Double-charge detector (must be 0).
  - Crash-free sessions above 99.8%.
- **Observability.**
  - OpenTelemetry traces from app to gateway to services, carrying the idempotency key as a span attribute.
  - Structured logs without PII.
  - Per-city dashboards.
  - On-call runbooks for PSP outage (switch to card or hide UPI), cache lag and shard failover.

### Security and privacy

- **Auth.** OTP login with rate limiting and device binding. Short-lived JWTs; refresh tokens kept in
  Android Keystore / iOS Keychain. Certificate pinning with a backup pin.
- **Data protection (DPDP Act 2023).**
  - Collect only what a visit needs.
  - Addresses are encrypted at rest and shown to the professional only from about 2 hours before the
    visit until 2 hours after.
  - Phone numbers are masked through call bridging.
  - Data is erased on account deletion, with retention limits on bookings kept for tax.
- **Payments.** Card data never touches our servers; the PSP's SDK handles it, which keeps us in PCI
  scope SAQ-A. UPI goes through intents or collect requests.
- **Authorisation.** Every booking query is scoped to the authenticated customer; ids are unguessable,
  and the fake server already returns 404 for others' bookings.
- **Abuse:** WAF, bot detection on OTP and holds, and anomaly alerts on refund rates.
