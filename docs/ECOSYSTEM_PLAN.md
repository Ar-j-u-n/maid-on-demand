# Ecosystem plan: what we have, what we need

This plan covers the whole system: the customer app, the partner app, the backend (`maid-booking`, our
BFF), and a new admin portal. It comes from a full walk-through of Pronto and Snabbit on 19 December 2026
(everything except payment and confirmation), set against our code as it stands today. The screen-level
comparison is in [COMPETITIVE_REVIEW.md](COMPETITIVE_REVIEW.md).

## The four parts

| Part | Who uses it | Today |
|---|---|---|
| Customer app (`shared`, Android, iOS) | Households | Built: sign-in, search, professional profile, checkout, bookings, cancel |
| Partner app (`partner`, Android, iOS) | Professionals | Built: sign-in, jobs, visit with start code, availability, earnings |
| BFF (`maid-booking`, Spring Boot) | Both apps, and the admin portal | Built, but data is in memory and lost on restart |
| Admin portal | Operations team | **v1 built in step 4** (web, Kotlin/Wasm, served by the BFF at `/admin/`) |

## Rules the competitors run (input for our rule engine)

All of these were seen in Pronto's app or its published policy. Snabbit's are similar.

- **Prices.** Each service is priced by duration (30 min ₹47, 60 min ₹79, 90 min ₹119, 120 min ₹158),
  with a struck "original" price. Bundles have fixed durations (90 min ₹239, 120 min ₹319).
- **Fees and tax.** Item total + professional service fee (₹5) + GST at 5% on the item and the fee. A
  tip is optional (₹20/30/50 or other), all of it goes to the professional, and 5% GST applies to it.
- **Busy-slot surcharge.** Some start times cost +₹10 or +₹20, shown on the slot itself.
- **Slots.** Starts every 30 minutes from 9:00 to 19:30, grouped into morning, afternoon and evening, for
  today plus the next few days. The professional arrives within 30 minutes of the chosen time. When
  nothing is free: "No slots available today, more may open later."
- **Instant.** Has its own hours ("Back at 7AM"). When everyone is busy, the app sends you to schedule
  instead.
- **Cancellation, scheduled.** More than 6 h before the start: 100% refund. 3–6 h: 50%. Under 3 h or a
  no-show: nothing. Once a professional is assigned, some changes are locked.
- **Cancellation, recurring.** A single session is free to cancel up to 3 h before. Cancelling the
  plan keeps sessions within the next 3 h billable.
- **Cancellation by the company or the professional.** The customer chooses a reschedule, a full
  refund, or service credits.
- **Instant refunds.** Only if the professional didn't arrive, did different work, or couldn't finish.
- **Quality complaints.** Report within 24 h. The outcome is a partial or full refund, credits, or a
  re-service. Refunds are processed within 5 business days.
- **Damage cover.** Up to ₹6,000 per booking. Not on coupon bookings. Report within 24 h.
- **Referral.** You get ₹100 in wallet money after a friend books. The friend gets ₹50 off their first
  booking, valid for 30 days. You only unlock referring after your own first booking.
- **Wallet top-up bonus.** Top up ₹250, ₹500 or ₹1,000 and get 5% extra. Gift cards are available.
- **Pass.** 3 visits for ₹165 (instead of ₹750) for 30- or 60-minute bookings, valid for 30 days,
  one pass at a time. A cancellation within the allowed window credits the visit back.
- **Account deletion.** First resolve active bookings and wallet or pass balances. Then profile,
  addresses and history are removed, while finance records are kept as the law requires. Snabbit asks
  you to type "Delete" in a bottom sheet to confirm.

## Inventory

### BFF (`maid-booking`)

| Area | Have | Need |
|---|---|---|
| Booking types | SCHEDULED, INSTANT and RECURRING strategies; holds; per-professional locks; idempotency | Durations from 30 to 120 min; 30-minute starts; arrival window; instant hours and "busy" fallback; recurring exposed to the apps |
| Cancellation | `TieredCancellationPolicy` (24 h full, 2 h 50%) and full-refund policy | Tiers and windows from the rule engine; separate rules per booking type; cancellation by a professional or the company (reschedule, refund or credits); no-show |
| Pricing | One price per professional per hour; `Commission` percent | **Rule engine** (below): duration prices, struck price, busy-slot surcharge, fees, GST per component, tip, coupons, pass |
| Payments | Simulated card, UPI and wallet methods; mock gateway; refunds | Wallet payments that really debit a **wallet ledger** (below); split payment (wallet first, rest by UPI or card) |
| Wallet | `WalletPaymentStrategy` only checks a wallet id; no balance | **Wallet ledger** (below) |
| Partners | Sign-in, jobs, accept/decline, start with code, complete, earnings, schedule; `POST /maids` onboards a professional, live straight away | Self sign-up with **status** (applied → under review → approved → suspended → deleted); documents and verification; edits by admin; payout ledger |
| Customers | **Step 1:** customer accounts (name, email), `/me`, deletion with pre-checks (server side) | Saved addresses (labels, map pin, "for someone else"), home profile, delete-account screens in the app |
| Admin API | Admin role and sign-in; `GET /admin/audit`; account deletion with a reason (service only) | Every admin screen below, under `/api/v1/admin/**`, admin role only |
| Auth | **Done in step 1:** SMS code sign-in (simulated: 123456) for CUSTOMER, PARTNER and ADMIN; signed tokens checked on every call; ownership checks; professionals' numbers hidden from the public; both apps signed in by code | Real SMS provider; enforce in every profile once the web demo signs in |
| Storage | **Done in step 1:** PostgreSQL + Flyway behind the same ports (`postgres` profile); in memory by default | Database-level double-booking guard before running more than one instance |
| Audit | **Done in step 1:** audit log of sign-ins, account changes, deletions, bookings, payments, cancellations and professionals' actions; `GET /admin/audit` | Money movements (step 3) and admin edits (step 4) |
| Notifications | None | Booking status events (polling first, push later) |

### Customer app

| Screen | Have | Need (Pronto/Snabbit pattern) |
|---|---|---|
| Home | Search form | Address header, hero, **Instant / Schedule** tiles, service grid with + and length control, floating mini-cart, trust footer |
| Service page | None | Hero, rating, duration cards, how the visit goes, included and excluded lists, FAQs, frequently added together |
| Cart / checkout | Details form, method cards, price lines | Schedule bar, items with steppers, coupons, tip, contact, "About your service" sheet, **Bill details sheet** (fees, GST breakdown), saving line, policy in one sentence, "Add address and continue" |
| Schedule sheet | Date strip and hour chips on the profile | Day chips, morning/afternoon/evening, 30-minute chips with surcharges, sold-out state, arrival note |
| **My Bookings** | List and booking detail | Upcoming/Previous toggle, Help button, illustrated empty state, booking cards with status, detail with tracking steps, start code, cancel/reschedule, rate, help for this booking |
| Help | None | Structured help menu (bookings, payments and refunds, issue or safety, account) built from bottom sheets, not a chatbot |
| Money (wallet) | None | Balance, top-up with bonus, history, how it works, gift card (simulated) |
| Profile | Account rows | Dark header, edit profile, Pass banner, three tiles (Bookings, Money, Help), saved addresses, about, legal, log out |
| Addresses | Typed at checkout | Saved list, map pin, labels (Home, Parents, Other), receiver "for myself / someone else" |
| Referral, Pass, coupons | None | Referral page, Pass page, coupon page with code entry and empty state |
| **Delete account** | None | "Before you delete" checklist, then a bottom sheet where you type DELETE |

### Partner app

| Area | Have | Need |
|---|---|---|
| Joining | Self sign-up with an application, review status, fix and resend (step 6) | Documents (ID, references) |
| Jobs and visit | Inbox, accept/decline, start code, done | Online switch for Instant, offer with countdown, on my way, arrived, task checklist |
| Money | Statement of visits, tips, commission and payouts; simulated withdrawal (step 6) | A UPI ID on the profile |
| Account | Server, sign out, **delete account** (blocked while jobs or earnings are open) (step 6) | Profile editing, help |

### Admin portal (new)

| Area | What it does |
|---|---|
| Dashboard | New partner applications waiting for review, bookings today by status, cancellations, revenue, wallet liability, open complaints |
| Partners | List and search; **review new partners** (approve, reject, ask for documents); edit profile, services, prices, areas, availability; suspend; delete |
| Customers | List and search; view bookings and wallet; edit details; delete |
| Bookings | Find any booking; reassign the professional; cancel with a refund outcome; add notes |
| Rules | Edit prices, fees, GST, surcharges, slot hours, cancellation tiers, referral, top-up bonus, pass and damage cover, each with an effective date |
| Wallet | View any wallet's ledger; credit or debit with a reason (audited) |
| Catalogue | Services, durations, included and excluded lists, images |
| Audit | Who changed what, when |
| Admin users | Accounts and roles (operations, finance, super admin) |

## How the three new backend pieces work

### Rule engine

The rules above are mostly **numbers and windows that change**, not new logic, so this is a set of typed
rules with **parameters stored in the database**, not a general engine like Drools:

- one rule type per concern (pricing, slots, cancellation, refunds, promotions, pass, damage cover,
  deletion, partner commission), each a Java class with a parameter object;
- parameters saved as versioned rule sets with an effective-from time, edited in the admin portal;
- a **quote endpoint**: the app sends the cart (services, durations, slot, tip, coupon, pass) and gets
  back every line, the total, the policy text and the refund schedule;
- each booking keeps the rule-set version it was sold under, so a later price change never alters a
  past booking.

The apps stop doing these calculations. `core/rules` keeps only form checks, and the fake backend calls
the same rules, so tests still run offline.

**Built in step 2:** pricing (durations, GST included, busy-time surcharges where the largest wins, tip
options and limit), the slot grid, refund tiers (tips always refunded) and partner commission, as one
versioned `RuleSet` in `rule_sets`; `POST /quotes`, `GET /rules/current`, admin list and publish under
`/admin/rules`, and a cancellation preview. Version 1 equals the old fixed values, so nothing changed for
existing bookings. Promotions, Pass, damage cover and deletion rules come with steps 3 and 7; the admin
editor for rules came with step 7a.

**Built in step 7a:** the admin portal's *Prices and rules* page (`#/rules`). It shows the newest version in six
groups (prices with the boost, busy-time charges, booking times, refunds, the professionals' commission and time to
accept, and Money), each with an Edit sheet that publishes the next version now or from midnight on a chosen day,
with a required note. Every version is listed with its status (in force, starts later, replaced) and opens read-only
at `#/rules/{n}`. Publishing sends `baseVersion`: if another admin published in between, the server refuses with 409
`RULES_CHANGED` and the page reloads, so one admin can't quietly undo another's change. A professional's page shows
whether they take boosted visits (their own choice, made in the partner app). Instant visits now pay the busy-time
surcharge for the time the professional arrives, like a scheduled visit.

**Built in step 7b:** the portal's *Catalogue* page (`#/catalogue`): every service with its lengths, prices and
struck prices, on sale or not; adding and changing a service; the city price factors; and the version history. Each
change is published as the next catalogue version at once with `baseVersion` (409 `CATALOGUE_CHANGED` when someone
published in between). Bookings already made keep their prices.

**Built in step 7c, coupons:** the portal's *Coupons* page (`#/coupons`) sets up a code (a percent with a most-off,
or an amount; smallest order; first visit only or a number of uses per customer; an end date), changes it or
switches it off, and shows how many visits use it. Customers see the offers in the cart, type or pick a code, and
the bill shows the discount before GST. The platform pays it: the professional's payout is worked out as if the
customer had paid in full. Uses come from bookings, so a cancel gives one back.

**Built in step 7d, the Pass:** set in the rules (*Pass* group: on sale, price, visits, days, longest visit; ₹165 for
3 visits of up to 60 minutes in 30 days to start with). Customers buy it from the Pass page (Account, or the cart)
with UPI, card or their balance, simulated like every payment, and switch it on in the cart. One Pass at a time;
visits left are counted from bookings.

**Built in step 7e, weekly from the cart:** *Repeat weekly* (once, 2, 4 or 8 weeks) on a picked time books every
visit with the same professional, priced and paid together at checkout (one charge per visit). My Bookings lists the
visits with their status; cancelling a weekly booking cancels the visits still to come.

### Wallet

- **A ledger**, not a balance column: every entry is a credit or debit with a type (top-up, bonus,
  refund, referral, payment, admin adjustment, expiry), an amount, a reference and a time. The balance is
  the sum of the entries.
- Two buckets: **cash** (top-ups, refunds) and **bonus** (top-up bonus, referral) with expiry. Bonus
  is spent first.
- Rules from the rule engine: top-up bonus, referral amounts, expiry, the maximum share of a booking
  that bonus may pay.
- Refunds can go to the wallet straight away or back to the original method.
- The same ledger serves partners: visit earnings, tips and commission in, simulated withdrawals out.
- Money only moves inside one database transaction with an idempotency key. Top-ups use the
  existing simulated UPI and card methods. **No real payment provider.**
- A pass is a separate entitlement (visits or minutes left, expiry), not money in the wallet.

### Account deletion

The same rules apply to customers, partners and admin-initiated deletes:

1. **Pre-checks**: no active or upcoming bookings (customer) or jobs (partner); the wallet is empty
   or refunded; partner payouts are settled. The app shows these as a checklist, as Pronto does.
2. **Confirm** in a bottom sheet by typing DELETE.
3. **Remove personal data**: name, number, addresses and photos are replaced with placeholders.
   Bookings and ledger entries stay, linked to an anonymous id, because finance records must be kept.
   The account can no longer sign in.
4. **Admin delete** is the same, with a reason recorded in the audit log, and an admin can override
   pre-checks only with a reason.

## Suggested order

| Step | What | Why first |
|---|---|---|
| 1 ✅ | Database, accounts and roles, OTP (simulated), audit log; apps sign in by code. **Done 19 Dec 2026** | Admin edits, wallet money and deletion all need data that persists and a known user |
| 2 ✅ | Rule engine and quote endpoint; apps switch to it. **Done 19 Dec 2026** | Prices, slots and refunds are the base of every screen we redesign |
| 3 ✅ | Wallet ledger; Money screen; refunds to wallet; referral. **Done 19 Dec 2026** | Builds on the rules; needed before Pass and coupons |
| 4 ✅ | Admin portal v1: dashboard, partner review and editing, customers, bookings, delete. **Done 19 Dec 2026** | Partners can't sign up until someone can approve them |
| 5 | Customer redesign: home, service page, cart, schedule sheet, My Bookings, help, profile, addresses, delete account. **Look and main flow done 19 Dec 2026** (addresses and delete account still to come) | Uses steps 2–3. Can start in parallel against the fake backend |
| 6 ✅ | Partner app: sign-up and review status, earnings ledger, delete account. **Done 19 Dec 2026** | Uses steps 3–4 |
| 7 ✅ | Rules and catalogue editors in admin; Pass; coupons; recurring and Instant in the apps. **Done 20 Dec 2026** | Fill in the rest |
| 8 ✅ | The locked finishing list (below). **Agreed and built 20 Dec 2026** | Everything left before the user's final test |

## Decisions to discuss

1. **BFF shape.** One Spring Boot service with separate route groups per client (`/customer`,
   `/partner`, `/admin`) that return screen-ready data (recommended), or a separate BFF service in front
   of a core service?
2. **Admin portal technology.** Compose Multiplatform for the web, reusing our design system and
   `core` (recommended; it keeps the "only reusable components" rule across all three clients), or a
   separate React app?
3. **Database.** PostgreSQL with Flyway (recommended), run locally with Docker?
4. **Prices.** Pronto adds fees and GST on top of the tile price. Do we show all-inclusive prices
   (recommended) or itemise like them?
5. **Booking model.** Lead with "any professional, earliest time" and keep choosing a professional as
   a second path (recommended)?
6. **Instant.** In scope now, or after the admin portal?

## Built in step 3: Money

- **Server.** An append-only ledger (`ledger_entries`, unique per account and reference, so a repeated top-up,
  payment or refund is refused by the database). Two buckets: cash never expires; bonus is spent first and
  lasts 15 days. Top-ups of ₹100 to ₹10,000 with UPI or a card (simulated), 5% bonus from ₹250. `BALANCE` is a
  payment method; a short balance declines and keeps the hold. A Money payment is refunded to Money (cash first,
  the rest as fresh bonus); a card or UPI refund can go to Money with `refundTo: BALANCE`. Referral codes unlock
  after a first confirmed visit: ₹50 to the new customer at once, ₹100 to the friend after that customer's first
  visit is completed. Admins adjust balances with a note, audited. The limits are part of the rule set.
- **Apps.** A Money screen (balance, amount chips showing their bonus, how it works, invite friends, a friend's
  code, history), Money as a payment method at checkout (shown only as usable when it covers the whole bill),
  a refund choice in the cancel sheet, and Bookings and Money tiles on Account. The built-in backend runs the same
  rules. New design-system components: `HeroAmountCard`, `AmountChip`, `LedgerRow`, `ShortcutTile`, `IconLine`,
  `CopyableCode`, a wallet icon, and a content slot on `ConfirmSheet`; each is in the catalogue and is ready for
  the step 5 redesign and the partner app's earnings (step 6).

## Built in step 5 (first part): the Pronto-style redesign

Done before step 4, because the look was what most needed fixing. The layouts, flows and interactions follow
Pronto closely; the name, colours and illustrations are our own.

- **Design system.** Flat white cards on a light grey page instead of glass; a solid green `BrandHeader`; full-width
  rounded-rectangle buttons; a flat tab bar with a mint pill; mint-and-leaf selection everywhere. New components for
  the shop: service tiles, banners, option cards, how-it's-done steps, included and excluded lines, FAQs, a trust
  footer, slot and tip chips, cart rows, timelines, benefit badges, illustrated empty states and the drawn
  illustrations. Glass is kept only for the sign-in screen. The partner app picks all of this up unchanged.
- **Customer app.** Tabs are now **Home / Bookings / Money**; the profile opens from the avatar on Home.
  - Home: the area in the green header (tap to change; remembered), a banner, "Services we offer" as a grid with
    today's lowest price and the average rating, a Money offer, why to trust us, and real figures.
  - Service page: green banner with art, rating, the 60-minute option with **Add**, how it's done, included and
    excluded, FAQs, and a bar with **Schedule** once added. "See all professionals" keeps the old list.
  - Schedule sheet: day tiles, Morning / Afternoon / Evening, start times with their extra charge, and the
    professionals free then, top-rated first (the customer can pick another). This is decision 5 above:
    "earliest time, any professional" first, choosing a professional second.
  - Cart: selected location, the scheduled time with **Change**, the visit, a tip card with "Popular", contact and
    address in a sheet (**Add address and continue** until filled), pay with, "About your service" and the bill as
    sheets, the cancellation policy as points.
  - My Bookings with Upcoming / Previous and an illustrated empty state; Money with the balance card, the 5% offer,
    amount boxes with bonus tags, benefits, how it works; a dark profile header with three tiles and a list.
- **Not yet (at the time):** Help as a structured menu and delete account; both are in step 8. Lengths of 30 to 240
  minutes and saved addresses came with the server-driven shop.

## Built in step 6: the partner app

- **Server.** Any number can sign in as a partner; the account has no professional until it applies.
  `GET /partners/me` says where it stands (not applied, applied, approved, rejected with the reviewer's reason,
  suspended). `POST /partners/applications` creates the professional as `APPLIED`, or sends a rejected one back for
  review. Payouts: `GET/POST /partners/{id}/payouts` give a statement (every visit with commission and tip, kept
  late-cancellation fees, payouts) and a simulated withdrawal to UPI, at least ₹100 unless it takes everything,
  safe to repeat with the same key, recorded in the ledger account `payouts:<id>` and the audit log. Deleting a
  professional's account is blocked while earnings are unpaid (`UNPAID_EARNINGS`).
- **Partner app.** After sign-in, an approved professional goes to Jobs; anyone else to the joining screen: the
  application form (about you, area, days, hours and prices, using the same schedule editor as Availability),
  then the review status, which checks again every 30 seconds and opens Jobs on approval. A rejected application
  shows why and opens the form filled in. Earnings is now a statement with **Withdraw to UPI** in a `FormSheet`.
  Account (and the joining screen) can delete the account with `DeletionSheet`, which signs out on success. If a
  professional is suspended while signed in, the tabs close and the status shows instead.
- **Design system.** New: `DeletionSheet` (catalogue entries for the open and the blocked state). The deletion
  models (`DeletionCheck`, `DELETE_CONFIRM_WORD`) moved to `core/model` so every client shares them.
- **Tests.** Server: 2 new API tests (sign-up, apply, reject, re-apply, approve; payouts, idempotent withdrawal and
  deletion blocked by unpaid earnings), 239 in all. Apps: new HTTP contract tests (new number, home, application,
  statement, withdrawal key, deletion) and view-model tests (sign-up, application checks, rejection and resend,
  approval by polling, withdrawal limits and one payout per key after a lost answer, deletion blocked then done).
- **Not yet:** documents for review (ID, references), a UPI ID on the profile (the payout goes to a simulated
  one), and the customer app's own delete account (step 5).

## Built in step 4: the admin portal

- **Server.** Professionals now have a status: applied, approved, rejected, suspended, deleted, with only the
  allowed moves between them. Only approved professionals appear to customers. `AdminService` and
  `/api/v1/admin/**` (admin token always required, whatever `auth.enforce` says) give a dashboard, lists with search,
  partner review, editing, suspension (signs the person out), deletion with the same checks as self-delete,
  customer editing, suspension and deletion, Money adjustments, and bookings: notes, cancel with the refund to the
  card or UPI or to Money, and moving a booking to another professional who offers the service and is free then
  (both professionals are locked, so two admins can't double-book a professional). Every change is in the audit log with its
  reason. The server serves the portal at `/admin/` when started with `--admin.portal-dir`. Two applicants are seeded.
- **Portal.** A Compose Multiplatform web app (`admin/`, Kotlin/Wasm) on the same design system and `core` as the
  apps: sign-in by code over the moving login, a side navigation with a count of applications waiting, Dashboard,
  Professionals, Customers, Bookings and Activity. Every change opens a `FormSheet` that asks for a reason where
  one is needed and shows the server's refusal in place. Links work: each page has its own address
  (`#/partners/pro-asha`), and the browser's back button works. The start code is never shown.
- **Design system.** New: `WorkspaceLayout`, `SideNav`, `PageHeader`, `SearchField`, `DataTable`, `FigureTile`,
  `ActivityRow`, `FormSheet`, with catalogue entries. `designsystem` and `core` now also build for the web.
  `CodeInput` accepts typing on the web (it never placed its hidden text field before).
- **Tests.** Server: 5 admin API tests (roles, review, suspend, edit, delete, notes, reassign, cancel, customer
  changes). Portal: 15 tests of its state holders and routes against a fake `AdminApi`.
- **Not yet:** documents for review (ID, references), editing a professional's hours and prices from the portal
  (the API exists; the professional still does it in the partner app), admin users and roles (one admin role
  for now), and the catalogue editor (step 7b). The rules editor came with step 7a.

## Built after step 6: second redesign and pan-India

- **Look.** Every drawn illustration, sparkle, slogan banner, dark-green header and all-caps label is gone. Real
  photos (free Unsplash licence, `docs/IMAGE_CREDITS.md`), the Lexend font, white pages and one bright green.
  Snabbit's floating pill for the tabs (Home, My Bookings, Profile); the rest follows Pronto: the address
  in a green home header with the Money balance as a chip, a photo service grid, photo-topped service pages,
  a white list-style Profile. Money opens from Profile, the home header and the cart.
- **Pan-India.** See `docs/PAN_INDIA.md`: any address, 30 known cities, location or typed address, saved
  addresses, a waitlist where nobody works yet; partner applications and the admin portal take a city.
- **Still open from step 5:** visit lengths of 30 to 120 minutes and customer account deletion. Step 7 is next.

## Built after the redesign: server-driven shop

The customer app now shows only what the BFF sends (contract: `docs/SERVER_DRIVEN_API.md`).

- **One backend.** The built-in demo backend is gone from the apps; tests keep a fake. The app's words
  (`content/copy/customer.en.json` on the server), services, prices, photos (`/media/**`), Instant
  availability, bills, slots and address checks all come from the server.
- **Pronto-style cart.** Nineteen tasks across cleaning, kitchen, laundry, home help and care, each with its
  own lengths. Add from the home grid or a service page ("Frequently added together" under each), choose
  Instant or a slot, tip, pay. The server picks one professional who can do every task.
- **Map.** "Use current location" and "Add a new address" open an OpenStreetMap map under a fixed pin; the
  server says which city and area the pin is in and whether we serve it. The tile server is server config.
- **No glitches.** Catalogue and words are kept on the phone, so service pages open at once; anything still
  loading shows grey placeholders, never a jump. Pages slide in and out (and follow the back gesture);
  tabs cross-fade.
- **Header.** Wallet (balance shown only when above zero), gift (the referral reward) and profile, as Pronto.

## Step 8: the locked finishing list (agreed 20 Dec 2026)

Nothing is added to or dropped from this list without the user agreeing.

**Customer app**
1. Delete account, blocked while the customer has Money or unused Pass visits (as well as upcoming visits).
2. Help as a structured menu.
3. Reschedule a booking.
4. Complaints about quality (report within 24 h: refund, credits or a repeat visit).
5. Damage cover (up to ₹6,000 a booking, not on coupon bookings, report within 24 h).
6. When the company or the professional cancels: the customer chooses a new time, a full refund or credits.
7. Instant refunds when the professional didn't arrive, did different work or couldn't finish.
8. Gift cards (simulated payment).

**Partner app and admin portal**
9. Documents for review at sign-up (simulated uploads: stored files, no real ID check).
10. A UPI ID on the professional's profile, used for payouts (still simulated).
11. Editing a professional's hours and prices from the admin portal.
12. Admin users and roles.

**Relationship and trust**
13. Rating a visit (customer rates the visit; professional rates the household).
14. "On the way" and "Arrived", tapped by the professional, seen live by the customer.
15. Favourite professionals and "Book them again" from home.
16. Extend a visit while it is in progress, paid as an extra.
17. Refund status in Help.

**Checks**
18. Build and run the iOS app on the simulator with everything above.

**Production fixes (from ARCHITECTURE.md known debt)**
- Rate limiting on public endpoints.
- More than one server instance (database locks, events between instances).
- Release builds: the server address is a setting per build (localhost stays the default until there is a host).
- Push notifications: everything up to sending, with a simulated sender until there is a Firebase project and an
  Apple key.
- Two checkouts at once can't use a one-use coupon twice or buy two Passes.
- Server sentences built in Java move to the word list.
- Idempotency fingerprints treat 54.6 and 54.60 as the same amount.
- A 409 detail never names an internal professional id.
- The live updates stream closes on sign-out.

Out of scope, as before: real SMS, real payments, Hindi and Kannada translations.

**Built in step 8:** every item above. The server README's *Step 8: finishing features* lists the endpoints, error
codes and settings; ARCHITECTURE.md lists what is still simplified. In short:
- Help is a menu of topics with the customer's own reports and refunds and when each lands. A visit can be reported
  within 24 hours: not arrived, other work or unfinished (refunded at once, up to two in 90 days), poor quality or
  damage (up to ₹6,000, not on coupon bookings), settled by the support team on the portal's *Support* page with a
  refund, Money credits or a repeat visit (paid as credits).
- A visit can be moved up to 2 hours before it starts, twice; the difference is charged or refunded. When nobody can
  serve a visit, the customer chooses a new time, a refund or Money with a 10% bonus, and is refunded after 3 days.
  The professional taps *On my way* and *I've arrived*; the customer sees both live. A visit in progress can get 30 or
  60 more minutes once the professional accepts.
- Customers delete their account from Account (blocked by upcoming visits, Money left or Pass visits left), buy and
  redeem gift cards in Money, rate visits (professionals rate households), and book favourite professionals again
  from home.
- Professionals add an ID photo (a demo picker with sample images) and two references after applying, and a UPI ID
  that payouts go to. Admins edit a professional's hours and prices, and have roles: Owner, Operations, Finance and
  Support, each seeing and changing only its part of the portal; owners manage admins on the *Admins* page.
- Rate limits, several servers sharing locks and live updates through PostgreSQL, push notifications up to sending
  (simulated sender), a server address per release build, coupon and Pass purchases safe against two checkouts at
  once, amounts like 54.6 and 54.60 treated alike for retries, live updates closed on sign-out, and the customer's
  server sentences taken from the word list.
