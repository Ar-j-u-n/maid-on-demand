# Maid on Demand: design

Five pages: the app as built (Part A) and how we would take it to production (Part B). The longer notes, with
every test file, the partner app and the design system, are in [docs/DESIGN_FULL.md](docs/DESIGN_FULL.md).

## Part A: the app as built

### 1. Architecture

Everything except two entry points, a key-value store and the HTTP engine is common Kotlin, shared by Android and
iOS. Dependencies point one way: platform shell → UI → core interfaces ← backends.

```mermaid
flowchart TB
  subgraph Platform["Platform shells (tens of lines each)"]
    A["androidApp: Activity, SharedPreferences"]
    I["iosApp: SwiftUI host, NSUserDefaults"]
  end
  subgraph UI["shared + designsystem (Compose Multiplatform)"]
    NAV["NavHost, type-safe routes"] --> SCR["Screens (stateless)"]
    SCR --> VM["ViewModels + SavedStateHandle"]
    DS["designsystem: tokens and every component"]
    G["AppGraph: manual DI, picks the backend"]
  end
  subgraph Core["core (no UI)"]
    CE["CheckoutEngine: hold → pay → confirm"]
    REP["Repositories + RetryPolicy"]
    API["MaidApi / StoreApi / ... interfaces"]
    NET["SimulatedNetwork (debug only)"]
    CLK["AppClock (IST)"]
  end
  BI["builtin: in-process backend<br/>(default for a fresh build)"]
  HTTP["HttpMaidApi: Ktor client"]
  MB[("maid-booking server<br/>(optional, Spring Boot)")]
  A --> G
  I --> G
  VM --> CE --> REP --> API
  SCR --> DS
  API -. implemented by .-> BI
  API -. implemented by .-> HTTP --> MB
  BI --> NET
  HTTP --> NET
```

- **Backend behind interfaces.** The app talks only to `MaidApi`, `StoreApi`, `BookingChangesApi` and their siblings.
  Two implementations exist. The built-in one (`:builtin`) runs in the app process with realistic latency and the
  server's rules, words and photos (a committed snapshot, re-synced from the server at build time when it's
  present). `HttpMaidApi` talks to the real maid-booking server. The developer menu switches between them at run
  time; `-Pmaid.backend=server` changes the default.
- **The backend decides.** Prices, refunds, slots and the words on screen come from the backend. The app checks
  forms for instant feedback only; the backend's answer is the gate. Errors map by HTTP status and a problem
  `code`, never by message text.
- **Design system as a module.** Screens may not style anything themselves; every component lives in
  `designsystem` with a catalogue entry. A second app (the partner app) reuses it and `core`.

### 2. State and navigation

```mermaid
flowchart LR
  SignIn --> Home
  Home --> Service --> Cart --> Pay["Hold and pay"] --> Confirmation
  Home -->|Schedule for later| Schedule --> Cart
  Home -->|Choose your professional| Search --> Results --> Profile --> Review["Review and pay"] --> Pay
  Service -->|See all professionals| Search
  Tabs["Tabs: Home, My Bookings, Profile"] --> MyBookings --> Detail["Booking detail, tracking, cancel"]
```

- **Routes** are `@Serializable` classes carrying strings only, so the back stack restores after process death.
- **ViewModels** own state as one `StateFlow` each; screens render it. They outlive rotation, and the object graph
  lives in `Application`.
- **Process death:** forms, the chosen slot and the checkout snapshot (step, booking id and both idempotency keys)
  are in `SavedStateHandle`. A restored checkout asks the backend for the booking's status before doing anything.
- **Restarts:** session, simulation settings and the built-in backend's data are in the key-value store.

### 3. Booking and payment, from Pay to confirmation

Both booking paths, the cart and the chosen professional, run the same `CheckoutEngine`.

```mermaid
sequenceDiagram
  autonumber
  participant U as Customer
  participant E as CheckoutEngine
  participant R as Repository (retry)
  participant B as Backend
  U->>E: Pay (a second tap is ignored: the step is already HOLDING)
  E->>R: hold slot [key B]
  R->>B: create booking
  alt slot taken meanwhile
    B-->>E: SLOT_TAKEN → "Pick another time", nothing charged
  else held for 10 minutes
    B-->>E: PENDING_PAYMENT
  end
  E->>R: pay [key P]
  R->>B: charge
  alt declined
    B-->>E: DECLINED → "not charged", new key, retry or switch method
  else 500 or response lost
    R->>B: same request, same key P (backoff 0.5 s, 1 s, with jitter)
    B-->>R: replay of the first result: one charge only
  else bank pending
    B-->>E: PENDING → CONFIRMING: poll status for about 30 s
    Note over E: still unknown → only "Check status" is offered, never Pay again
  end
  B-->>E: CONFIRMED → confirmation with booking reference and start code
```

### 4. Edge cases

| Handled | How |
|---|---|
| Double tap on Pay | The step changes synchronously before any request; `pay()` is ignored while busy |
| Lost response, retry | One idempotency key per logical write, reused on retry and after process death |
| Two customers, one slot | The backend serialises holds; a test races 50 holds on one slot and exactly one wins |
| Timeout vs declined vs pending | Three outcomes: retry with the same key / "not charged" with a new key / poll, never re-pay |
| Hold expiry | 10 minutes; paying an expired hold says so and frees the slot |
| Process death, rotation | Restored from `SavedStateHandle`; tested by rebuilding view models from a saved handle |
| Offline, slow network | Offline banner and states, reload on reconnect, skeletons while loading, pull to refresh |
| Invalid input | Mobile number, name, address, past or too-far dates, off-hour slots: checked in the UI and again by the backend |
| Device time zone | `AppClock` is IST everywhere; tested by moving the emulator to New York |
| Cancel twice or too late | Backend refund rules; an idempotent cancel key kept across process death |

**Not handled, on purpose:** device clock skew against the server (the backend would send `serverTime`); a hold
left behind by an uninstall (it expires); several devices editing one booking at once; iOS restoring the screen
after the app is killed (the backend keeps the booking safe; My Bookings shows it).

### 5. Trade-offs

1. **Hold, then pay** instead of one "book and pay" call. One more round trip, but a slot is secured before money
   moves, and "slot gone, nothing charged" never mixes with "charged, slot safe".
2. **Poll an unknown payment instead of trusting the client.** Up to about 30 s of waiting on bank delays, but no
   double charge and no claimed success that wasn't seen.
3. **A built-in backend with the server's rules, not a thin mock.** More code (rules, words, photos), but the app
   behaves the same with or without the server, and the same interfaces serve both. Words and rules are copied from
   one source, the server, and a test fails if the copy drifts. The rules are held to the server's by one set of
   contract scenarios run against both (README, *Contract tests*).
4. **Manual DI in one `AppGraph`** instead of Koin or Hilt: compile-time checked and identical on both platforms;
   it grows linearly with the graph.
5. **The backend prices and the app shows the quote.** The app never adds a bill up itself, so a pricing change
   needs no app release.

### 6. With more time, in priority order

| # | Item | Effort | Why it waited |
|---|---|---|---|
| 1 | UI and screenshot tests (Compose UI test, Paparazzi) and CI running JVM and iOS tests | 3–4 days | Logic is covered by 420 unit tests; screens were checked by hand on devices |
| 2 | Persist Compose saved state on iOS, so checkout resumes after the app is killed | 2 days | Money is already safe on the backend; only the screen is lost |
| 3 | `serverTime` in responses to remove device clock skew | 1 day | Needs a server contract change; the built-in backend shares the device clock |
| 4 | Local cache for My Bookings (SQLDelight) and real connectivity monitors | 3 days | Online-first is correct for booking; the cache only speeds up reads |
| 5 | Accessibility pass (TalkBack/VoiceOver order, dynamic type), Hindi and Kannada, dark theme | 1 week | Semantic roles and descriptions are in; a full audit needs real users |
| 6 | Built-in backend parity for weekly visits, moving a visit and extra time | 3 days | These work against the server; on the built-in backend they say so |

## Part B: taking it to production

### Assumptions

Five cities (Bengaluru, Mumbai, Delhi NCR, Hyderabad, Pune); 5 M registered customers, 500 k monthly actives,
about 150 k bookings a day, peaking at 7–9 AM and 6–8 PM; 50 k professionals; search reads outnumber writes about
50 to 1. Most customers are on mid-range Android over patchy 4G and pay by UPI. Targets: 99.9% availability for
search, 99.95% for payments, and never a double charge.

### 1. APIs and the client-server contract

```
POST /v1/auth/code {mobile}                    → {challengeId}        POST /v1/auth/verify → {accessToken, refreshToken}
GET  /v1/search?city&area&service&date&timeOfDay&minRating&maxPrice&cursor → {results, nextCursor}
GET  /v1/professionals/{id}?service&date       → {profile, price, openSlots, serverTime}
POST /v1/quote                                 → {lines, total, gstIncluded, refundSteps}
POST /v1/bookings            Idempotency-Key   → 201 PENDING_PAYMENT {holdExpiresAt} | 409 SLOT_TAKEN
POST /v1/bookings/{id}/pay   Idempotency-Key   → SUCCEEDED | PENDING {upiIntent} | 402 DECLINED
GET  /v1/bookings?updatedSince&cursor           POST /v1/bookings/{id}/cancel  Idempotency-Key
```

Errors are RFC 7807 problem+json with a stable `code` and a `retryable` flag. Every response carries `serverTime`.
Idempotency keys live 24 hours, keyed by (customer, key) and checked against a request fingerprint. Words, prices and
rules are server-driven, so most changes ship without an app release. A minimum-version endpoint forces upgrades
when a contract has to break.

### 2. Booking and payment at scale

- **Holds:** an insert into `slot_reservations` with `UNIQUE(professional, start)` over active rows. The database is
  the arbiter, so a race ends in a clean 409. A sweeper expires holds after 10 minutes.
- **Sharding by city:** bookings never cross cities and peaks are local.
- **Payments:** our payment id is the PSP's idempotency key; the PSP webhook is the source of truth and the client's
  report is a hint. A reconciliation job settles anything PENDING for 15 minutes. Money that arrives after a hold
  expired and the slot was re-sold is refunded automatically.
- **Freshness:** an outbox row per state change feeds Kafka, which updates the availability cache, notifications and
  analytics. Search reads the cache (about 30 s staleness); booking re-checks in the database.
- **Hot slots:** per-user rate limits and at most two active holds per customer.

### 3. Offline and sync

The app caches My Bookings and recent searches locally, shown at once with "as of". Booking and paying stay online
only, because they need a live slot check; the app says "You're offline" instead of queueing them. A cancel can be
queued with its idempotency key. Push (FCM/APNs) announces booking changes; on open the app asks for
`bookings?updatedSince=`. Live tracking polls only while its screen is open.

### 4. Release and operations

A weekly train: CI runs JVM and iOS tests and screenshot tests; Play internal → 5% → 25% → 100%, TestFlight →
phased release. Remote flags gate new payment flows, with a kill switch per payment method. We watch hold success
rate, payment success by method and bank, PENDING payments older than 5 minutes, a double-charge detector that must
read 0, p95 search latency under 300 ms and crash-free sessions above 99.8%, per city. Traces run from app to services
with the idempotency key as an attribute; logs carry no personal data.

### 5. Security and privacy

Code sign-in with rate limits; short-lived access tokens with refresh tokens in Keystore/Keychain; certificate
pinning with a backup pin. Card data never touches our servers (the PSP's SDK, PCI SAQ-A); UPI goes through intents.
Under the DPDP Act 2023 we collect only what a visit needs. Addresses are encrypted at rest and shown to the
professional only around the visit, and phone numbers are masked by call bridging. Deletion is honoured, with only
tax records kept. Every query is scoped to the signed-in account, and ids are unguessable.

**Build first:** the database-arbitrated hold, PSP webhooks with reconciliation, idempotency and the double-charge
alarm, because money and slots are where trust is lost. **Defer:** the search cache and Kafka fan-out (a read
replica is enough at launch), offline cancel queueing, and certificate pinning until a key-rotation process
exists.
