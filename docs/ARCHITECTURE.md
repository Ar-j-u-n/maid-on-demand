# Architecture: start here

One page for a developer new to Maid on Demand. It says where things live and which rules hold everything
together, and links to the longer documents rather than repeating them.

## The system

```mermaid
flowchart LR
  C["Customer app<br/>Android + iOS<br/>(shared)"] --> S
  P["Partner app<br/>Android + iOS<br/>(partner)"] --> S
  A["Admin portal<br/>Kotlin/Wasm<br/>(admin)"] --> S
  W["Web pages<br/>customer + ops console<br/>(plain JS)"] --> S
  S[("maid-booking<br/>Spring Boot 3.5<br/>../maid-booking")] --> DB[("In memory,<br/>or PostgreSQL")]
```

The three Kotlin clients share `core` (models, HTTP clients, repositories, checkout) and `designsystem`
(tokens and every UI component, with a live catalogue). The server owns the rules, the words and the photos:
the customer app's text and images come from the server (`/app/bootstrap`, `/app/home`, `/catalogue`), so most
changes need no app release.

| To learn about | Read |
|---|---|
| What each app does, how to run it | [README.md](../README.md) |
| Why it is built this way, state machines, tests | [DESIGN.md](../DESIGN.md) |
| The server's API, sign-in, errors, storage | [maid-booking README](https://github.com/Ar-j-u-n/maid-booking/blob/main/README.md) |
| The server-driven screens and their JSON | [SERVER_DRIVEN_API.md](SERVER_DRIVEN_API.md) |
| UI components and their rules | [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md) |
| Rules an agent or a reviewer enforces | [CLAUDE.md](../CLAUDE.md) |

## A booking, end to end

1. The customer signs in: `POST /auth/code`, then `/auth/verify` returns a token, sent as `Bearer` on every call.
2. Home and the shop are one server page each (`/app/home`, `/catalogue`): sections, words, photos.
3. The cart is priced by the server on every change (`/cart/quote`): lines, GST, total, in paise.
4. `POST /cart/bookings` with an `Idempotency-Key` makes a 10-minute hold and picks the professional.
5. `POST /bookings/{id}/payments` with its own key pays with a simulated instrument. A lost answer is retried
   with the same key and returns the first result; `CheckoutEngine` never pays twice (DESIGN.md, Part A).
6. The partner accepts and starts the visit with the customer's start code. The booking response carries
   `cancel: {allowed, reason}`, worked out by running the server's own cancel rule, so the app's button and
   the server can never disagree.
7. Both apps hold `GET /events` open while on screen (`ServerLiveChanges` in `core/live`). When the partner
   accepts, the customer's booking screen reloads by itself; a new or handed-on job appears in the partner's
   inbox the same way. If the partner declines, gives up or doesn't answer, `Dispatcher` hands the booking to
   the next free professional nearby, or refunds it in full if there is nobody (README, *Hand-on, not cancel*).

## Security model (server)

- **Secure by default.** Sign-in is always required. Without the `dev` profile the server refuses to start
  unless `AUTH_TOKEN_SECRET` is set (32+ characters), and it refuses a fixed sign-in code or `auth.enforce:
  false` outside `dev`. `application-dev.yml` holds every laptop convenience (code 123456, admin 9000000099).
- **Access by handler, not by URL.** Every API handler has an `@Access` level, read from the handler Spring
  actually chose. A handler without one is refused, and `AccessRulesTest` fails the build if one is missing.
- **Ambiguous paths are refused** before routing (`StrictPathFilter`: `;`, encoded `/ \ . %`, `//`, dot
  segments), so `/admin;x=1/...` or `/%61dmin/...` can't slip past a rule.
- **Ownership is checked twice:** the server takes the customer from the token, and `Ownership` refuses a
  booking, payment or job that isn't the caller's (fail closed when nobody is signed in).
- **Device details and integrity:** every request says which app, build and phone sent it (`X-Client-*`,
  `X-Install-Id`; no hardware ids). The server cleans them, logs them on every line of the request and keeps them
  with the session; admins see and sign out an account's devices. Sensitive actions can require a Play Integrity or
  App Attest proof per action (`integrity.actions`: off, record, block), all off until the apps are published
  (server README, *Devices and device integrity*; privacy in [DEVICE_DATA.md](DEVICE_DATA.md)).
- **Clients:** release builds have no developer menu, no simulated network and no server switch
  (`developerTools`); web pages keep the token for the tab only (`signin.js`); payments use simulated
  instruments only. The apps keep sign-in tokens in the Android Keystore or iOS Keychain (`SecretStore`), allow
  plain HTTP only in debug builds, and ship release builds shrunk and obfuscated by R8 (README, *Security*).

## Error contract

RFC 7807 problems. Every 401, 403 and 409 has a stable `code`; a 400 about particular fields carries
`errors: {field: message}` (one about the whole request has only `detail`, and the app files it under the field
the operation is about). Clients decide by status, code and field, never by message text, so the server can
reword or translate freely. The full list of
codes is in the server README (*Endpoints*).

## Tests

| Where | What | Command |
|---|---|---|
| maid-booking | domain, concurrency, storage (PostgreSQL when present), HTTP, access rules, safe settings | `./mvnw test` |
| `core` | HTTP contract against canned JSON, checkout money safety, wallet, pricing | `./gradlew unitTests` |
| `shared`, `partner`, `admin` | view models and state holders against fakes, release-build safety | `./gradlew unitTests` |
| `:testing` | not tests: `FakeServer`, `FakeMaidApi` and seed data for test source sets only | |
| live | the whole journey against a running server | `MAID_BOOKING_URL=… LiveServerSmokeTest` |
| contract | the same scenarios against the built-in backend and a real server (`BackendContract`) | `./gradlew unitTests` (built-in), `scripts/contract-test.sh` (server) |
| end to end | both apps on a simulator and an emulator against the server, one booking, recorded | `maestro/run-walkthrough.sh` |

Accessibility is checked on a device: every tappable element must have a name (a uiautomator scan finds
none without one on any screen of either app), targets are at least 48 dp, and screens are read at 130% text.

## Known debt

Ordered by how much it would hurt in production.

1. **Some server sentences are built in Java** rather than taken from the word list, so they can't be
   translated (Hindi and regional languages need this first).
2. **The partner app and admin portal keep their words in code** (English only); only the customer app is
   server-driven. A few design-system defaults are English too (`FailedState`, `SummaryCard`'s "Quick
   actions", `CodeEntryWords`).
3. **City pickers in partner joining and the admin portal use the app's built-in list**, not
   `GET /api/v1/cities`, so a city added on the server doesn't appear there until an app release.
4. **`auth.enforce: false` still exists** for three older HTTP test classes. The server refuses it outside
   `dev`; moving those tests to signed-in calls would let the mode be deleted.
5. **A 409 detail can name an internal professional id**; it should say who in words only.
6. **The two web pages are plain JavaScript without tests**; they are checked with a headless browser script.
7. **iOS doesn't restore a screen after the app is killed** (money stays safe; see README *Known issues*).
8. **`UnansweredJobSweeper` reads every booking each minute.** Fine for a demo; needs a query for pending,
    paid bookings asked more than `acceptWithinMinutes` ago (an index on `partner_decision, asked_at`).
9. **A series with visits already done can't be handed on**; giving it up withdraws the rest with a refund.
10. **The portal reads and writes the whole rule set through its own model** (`core/admin/AdminRules.kt`). A field
    the server adds later is left out of a version the portal publishes, so the server's default applies to it: add
    the field to `Rules` and `RulesWire.kt` when the server gains one.
11. **Coupon and Pass uses are counted by reading the customer's bookings** on every quote. Fine at demo scale;
    needs a query (or a counter kept in the same transaction) by customer and discount.
12. **Weekly visits are paid with one charge each.** A real provider would take one payment (or a mandate) for the
    series; here a decline part-way leaves the later visits unpaid until their hold lapses.
13. **The catalogue editor takes picture paths, not uploads.** An admin picks from the pictures the server already
    serves.
14. **No certificate pinning.** Left until the production server's certificates are settled (README, *Security*).

Fixed since this list was first written (details in the server README, *Production safeguards*):

- Rate limits on every endpoint, per address and per account (server README, *Rate limiting*).
- Several servers: PostgreSQL advisory locks and `LISTEN/NOTIFY` for live updates (*More than one server*).
- Release builds need an `https://` server address and refuse to build or start without one (*Release builds*).
- Idempotency fingerprints compare amounts by value (*Idempotency fingerprints*).
- Pushes: FCM and APNs senders, simulated until credentials are set (*Push notifications*).
- The live stream closes on sign-out, suspension and deletion (*Stream closes on sign-out*).
- Coupon and Pass races: one checkout lock per customer (*Coupon and Pass races*).

### Known debt from step 8

- `mine()` and the report checks scan the customer's bookings, and the admin list scans all cases. That is fine at demo scale; at production scale they need indexed queries (the `support_cases` indexes exist).
- No photo upload for damage or quality reports.
- The customer isn't told live when a report is decided. They see it on their next visit to Help or the booking, which both refresh on resume. A push or live-change event would close this gap.
- A second money-back on an already refunded payment must use credits, because `Refunds` allows one refund per payment.
- The old `account.help.*` copy keys are now unused. They were left in place, because only new keys may be added in this step.
- Repeat visit is credits, not a booked visit (see above).

- **Two succeeded payments on one occurrence.** An extended visit has a payment for the extra time. Support refunds go through every payment of the visit (`Refunds.refundUpTo`); `PaymentRepository.findSucceededByOccurrenceId` still returns only one, so any new refund path for a started or finished visit must do the same.
- During a dearer reschedule there is a brief window, between the new charge and the old refund, where two payments are both SUCCEEDED.
- The policy numbers are in config, not the admin-editable RuleSet.
- The extension check ignores working hours (only busy time after the visit). A visit can run past the professional's day.
- A booking rebooked through NEW_TIME isn't linked from the old one in the app (`recovery.newBookingId` is sent but not used); the customer finds it in My Bookings.
- The customer app's time picker in `BookingChangesUi.kt` repeats the cart's `SlotSheet` layout (same design-system chips) rather than sharing a composable. Refactoring `SlotSheet` would have meant moving cart code. Worth extracting `TimePicker` into `ui/components` and using it from both places later.
- `HttpBookingChanges` uses the customer app's `SimulatedNetwork` when given one, but not the developer menu's staged failures (a declined payment instrument, a taken slot).
- No partner-side or admin view of reschedule history beyond the audit lines (`VISIT_RESCHEDULED`, `RECOVERY_*`, `EXTENSION_*`, `VISIT_ON_THE_WAY`, `VISIT_ARRIVED`, `BOOKING_CANCELLED_BY_COMPANY`), which the portal now labels.

- The redeem miss limiter is in memory and per instance. With several instances, a guesser gets 5 tries per instance per hour. It should move to a shared store (Postgres or Redis) before scaling out.
- Gift card codes are stored in plain text, in the jsonb column, so the buyer can see them again. They should be encrypted at rest, or shown to the buyer only once.
- `pending ratings` and `favourites` scan the customer's bookings, and the household summary reads all of a customer's ratings. That's fine at this size; add per-customer indexes and queries later.
- A customer whose last favourite booking was in another city gets "Book them again" with items for that city. The cart prices them in the current address's city.
- No push or notification nudges anyone to rate. The prompt appears only on Home and on the booking.

- **Document storage:**
  - The documents folder defaults to `${java.io.tmpdir}/maid-booking-documents` (`partner.documents-dir`). Production must point it at durable, backed-up storage, ideally encrypted at rest, or replace `DocumentStore` with an object store.
  - Images are not re-encoded, and EXIF (which can include location) is not stripped. Only the type and size are checked.
  - Nothing removes papers when a professional is deleted. The account-deletion flow should delete the photo and references.
- **Demo picker:** a real build needs a native camera or gallery picker (Android Photo Picker, iOS PHPicker) behind an interface passed in from the platform.
- **Portal role refresh:** the portal reads `/admin/me` once per page load. After an owner changes someone's role, that person's open portal keeps the old navigation until reload. The server enforces the new role at once.
- **UPI ID visibility:** the admin sees the UPI ID inside the DOCUMENTS card, so FINANCE (which can't read DOCUMENTS) doesn't see it there. A FINANCE view of payouts would be the place for it.
- **Owner by configuration:** an admin configured in `auth.admin-mobiles` counts as OWNER until a row says otherwise.

- Rate-limit counts are per server. A shared store would make them global; the `RateLimiter` port is ready for one.
- Live updates relayed through NOTIFY are best effort. Signals sent while a server's listening connection is down are
  missed until apps reconnect (they reload on `ready`).
- Pushes are sent for every booking change the live stream carries, including the customer's own actions. They are
  silent data pushes, but a smarter rule (only when no live stream is open, or only for changes the user didn't make)
  would save traffic.
- The apps use simulated push tokens until FCM and APNs are added (see the credentials table). Nothing on the phone
  shows a notification yet; the push only reaches the server's log.
- The iOS release check runs at launch, not at build time.
- Session-level advisory locks hold one lock-pool connection per thread inside a locked section. With more concurrent
  locked work than `cluster.lock-connections`, threads wait up to `lock-wait-seconds` and then fail.
- **No attestation verifier yet.** Play Integrity and App Attest need the apps published and signed, so the apps send
  no `X-Device-Attestation` and the server checks nothing (`NotConfiguredAttestationVerifier`); `block` mode is refused
  at start-up until a verifier exists. Device details are claims until then.
