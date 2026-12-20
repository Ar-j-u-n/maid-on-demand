# Competitive review: Snabbit and Pronto

Reviewed on 19 December 2026 on an Android phone (Samsung Galaxy S23): Snabbit 5.11.0 (signed in, Mumbai)
and Pronto 1.6.4 (first as a guest, then signed in). Both were followed as far as the pay button. No
booking or payment was made in either app, and the item added to Pronto's cart to see checkout was
removed afterwards.

Screenshots and side-by-side boards are kept outside the repo, because they show a personal address.
The boards put their screens next to ours: login, home, service detail, scheduling, checkout, and
account.

## What they are, in one line each

- **Snabbit: "one expert that does it all".** You don't pick a person. You book *a house help* for a
  duration (45 min to 2 h) at a 15-minute start time, or "Instant" (help within minutes). The expert does
  any task from a list. Pink brand, real photography, video hero.
- **Pronto: "one professional, 16+ home cleaning services".** Signed in, the home page leads with
  **Get Instant Service** and **Schedule for Later**, then a grid of single tasks (sweeping, utensils,
  bathroom, fridge, fan, ironing...) from ₹47 (₹125 struck through) plus an "Hourly Service" sold by
  time (30, 60 or 90 min at ₹47, ₹79, ₹119). Green brand, 3D product illustrations, a cart.
- **Ours: pick a professional, then an hour.** Search by service, locality and date, compare
  professionals, choose an hourly slot, pay, get a start code. A separate partner app accepts and runs
  the visit.

## The booking model is the biggest difference

| | Snabbit | Pronto | Ours |
|---|---|---|---|
| What you buy | Time with a house help (45/60/90/120 min) | Time (30/60/90 min) or single tasks, mixed in one cart | A one-hour visit for one service |
| Who comes | Assigned by Snabbit; favourites can be requested later | Assigned | You choose the professional |
| When | Today, tomorrow or the day after; starts every 15 min, Morning/Afternoon/Evening tabs, "Sold out" slots | Day chips, part-of-day tabs, 30-minute starts; busy slots cost more (+₹10 or +₹20); "arrives within 30 min" of the start | Seven days; starts on the hour |
| Instant | Yes ("Instant", help in ~10 min), shown as sold out when no one is free | Yes; outside hours the tile says "Back at 7AM", and when everyone is busy it asks you to schedule instead | No (30 min lead time) |
| Price shown | ₹99 for 60 min (₹199 struck), plus fees and tax at checkout | ₹79 for 60 min (struck original), optional tip, "You saved ₹171" | Flat per professional, fees included |

Both competitors converge on the same shape: **time with an assigned helper, now or later**, with a
list of what the helper will and won't do. Pronto adds single tasks on top for small jobs.

**Recommendation.** Keep "choose your professional" (it's what makes us different, and repeat
customers want a familiar face), but add a fast path in front of it: **"Book a house help: any expert,
earliest time"**, using duration and start time like Snabbit. The server already finds the earliest
slot per professional; auto-assigning means "take the best-rated professional who is free at that
time". Favourites then let people go back to choosing a person.

## Screen by screen

### Sign-in and first run

| They do | We do | Change |
|---|---|---|
| Snabbit: one-tap sign-in with the number on the phone (Truecaller), then OTP as a fallback; country code picker | A number field, no OTP (demo) | Add OTP for real accounts, and one-tap phone-number sign-in where the platform offers it |
| Snabbit: background grid of real home photos; Pronto: rows of 3D illustrations that scroll slowly | Drawn bubbles or a video slot | Our motion is already ahead; add **real imagery** of our services to the scene or ship the video |
| Pronto: "Skip login" and browse first | Login is required | Let people browse services and prices before signing in; ask for the number at checkout |
| Pronto: a notification explainer screen *before* the system prompt, showing three sample notifications | No notifications | When we add push, explain first with a bottom sheet, then ask |
| Both: location first (map pin, "Use current location"), then flat details, then **home size, residents, bathrooms, balconies, pets** (Snabbit) | Locality chips on every search, address typed at checkout | Saved addresses with a map pin, and a one-time **home profile** that sets duration and price |

### Home

| They do | We do | Change |
|---|---|---|
| Address and label in the header with a switcher | Nothing; locality chosen in the form | Address header with a sheet to switch addresses |
| A large video or photo hero with one promise | A form | A hero card with our promise and the next free time ("A helper free from 4:30 PM") |
| Two big entry tiles: **Schedule** and **Instant** | One form with many fields | Two tiles: "Book a house help" and "Choose a professional" |
| Promo carousel (refer and earn, starter pack with a live countdown) | None | One promo slot, used for a first-visit offer |
| Horizontal service cards with photos | A list of three services | Photo or illustration cards for each service |
| Trust strip: "100% police verified", "trained" | None | A trust strip that links to how professionals are vetted |
| The floating pill tab bar hides as you scroll down and comes back as you scroll up | Glass tab bar always shown, with the action bar stacked above it | **Hide the tab bar while scrolling**, and never stack two floating bars: when a screen has an action bar, hide the tab bar |

### Service detail

Snabbit's sheet is the clearest thing in either app: tabs per service, a **"What's included"** grid of
colour photos, then **"What's not included"** in greyscale with the labels struck through
("Inaccessible areas", "Moving heavy items", "Child, elderly, pet or medical care"). Schedule and Instant
stay pinned at the bottom.

Pronto's service page (signed in) is a long page rather than a sheet:
- a hero banner with the rating (4.9, 239k reviews);
- **duration cards** (30/60/90 min with prices) each with an Add button that turns into a stepper;
- **"How is the service done"** in three steps: plan, work, check;
- Included and Excluded lists, an FAQ accordion, trust numbers;
- **"Frequently added together"** (add-ons for the same visit);
- a floating **mini-cart bar** ("1 service, Go to cart") that stays over every screen once the cart
  has something in it.

We have one line per service ("Sweeping, mopping and dusting"). **Add an included/not-included sheet to
every service**, opened from the service card, built from one new design-system component. A short
"how the visit goes" (arrive and plan, work, walk-through with you) fits our start-code and mark-done
flow well, and costs nothing to build.

### Scheduling

Snabbit reveals one decision at a time: date (3 chips) → duration (4 cards with prices) → start time
(15-minute grid in Morning/Afternoon/Evening tabs, taken times greyed "Sold out") → Continue. An upsell
strip sits above the button.

Pronto puts scheduling in a bottom sheet opened from the cart: day chips, Morning/Afternoon/Evening
tabs, 30-minute starts, a **surcharge on busy slots** shown on the chip itself (+₹20), and the promise
"Professional arrives within 30 minutes of the selected time".

Ours shows the date strip and hour chips together on the professional's profile, which works. Changes:
- add **duration** (60 min today; offer 45, 90 and 120);
- **15- or 30-minute start times**, grouped by part of the day in a segmented control;
- show taken times as disabled "Taken" chips instead of hiding them, so the grid doesn't jump around.

### Checkout

Snabbit's cart:
- the item with the expert photo, date and time;
- an upsell (starter pack);
- **bill summary**: service price (struck original), "Expert mobility fee: 100% goes to expert",
  platform fee, tax, each label underlined and tappable for an explanation;
- a green **"Saving ₹100 on this order"** strip;
- **booking policy** accordion with exact times ("Cancel free until 5:00 AM, Sunday; ₹49 after; full
  charge once the expert arrives"; same for reschedule);
- a quote from one of their experts about earning her own salary;
- a sticky pay bar: **"Pay using PhonePe UPI"** (tap to change) and **"₹121 Pay Now"**.

Pronto's cart:
- a **"Schedule / Choose a time"** bar at the top, so the cart works for both Instant and later;
- a membership upsell ("Pronto Pass: 3 visits for ₹165");
- each item with its own duration stepper;
- coupons;
- **tip** chips (₹20/₹30/₹50, "100% goes to the professional");
- "About your service: 6 inclusions, 9 exclusions", opening the full lists;
- To pay with the saving called out ("You saved ₹171");
- a cancellation policy in one sentence: free more than 3 hours before the start.

With a single task in it instead (Sweeping & Mopping, 30 min, ₹47), the cart has the same layout,
without the Pass offer. It shows "3 inclusions, 5 exclusions" and "To pay ₹54.62, you saved ₹78", so
the fees and tax are added on top of the ₹47 on the tile. The button reads **"Add address and
continue"**: Pronto collects the full address only at the last step, after the customer has chosen
what to buy.

Ours: details form, payment method cards, price lines, pay. Changes:
- **say the cancellation policy with exact times before paying** (we compute refunds already; show
  "Full refund until 7 PM Saturday, half until 5 PM Sunday");
- a savings line when there's an offer;
- pay bar with the chosen method in it, so method choice doesn't need its own section;
- **reschedule**, which neither the server nor the app supports today.

### Bookings, profile and help

| They do | We do | Change |
|---|---|---|
| Empty states with an illustration and "Book now" | Text empty states | Add illustrations (in the design system) to `MessageState` |
| **Favourite experts** ("No repeat instructions, familiar face every time") and **Your experts** (everyone who visited) | "Book again" from a past booking | A favourites list and a "Book Asha again" shortcut on home |
| **Wallet** (cash and bonus), coupons, **refer and earn** (₹200; copy link or WhatsApp share) | None | Later: credits for refunds and referrals (simulated) |
| Pronto: **Money** is its own tab: top up ₹250/₹500/₹1000 and get 5% extra, gift cards, plain rules on expiry | None | Not now; if we add credits, refunds go there first so a cancelled visit is one tap to rebook |
| Pronto: a dark profile header with three big tiles (Bookings, Money, Help) above the list | Account rows | Put the three most-used actions as tiles above the list |
| **Help & support**: recent visits, refund status, searchable FAQ in tabs | None | A help screen: booking-specific help, refund status, FAQ |
| Profile as grouped cards with icons and chevrons | Account rows | Same pattern; we already have `NavRow` |
| Pronto: a "Help" pill on My Bookings | None | Help entry on bookings and booking details |

Not seen (neither test account had a past or current booking): live tracking ("Expert is on the
way", shown in Pronto's notification explainer), rating a visit, and reschedule. All three belong in
our plan.

## Visual design

What makes them feel modern is not glass; it's **imagery, clear hierarchy and one strong accent**.

1. **Imagery everywhere.** Snabbit uses real photography and video; Pronto uses one consistent 3D
   illustration style. We use none apart from initials. Pick one style for our own brand (Leaf green,
   warm light) and make service tiles, empty states and onboarding with it. The design system needs an
   `Illustration`/`ServiceImage` component and an asset folder in compose resources.
2. **One accent, used sparingly.** Pink (Snabbit) and green (Pronto) appear only on the primary action,
   selection and prices. We already do this with Leaf.
3. **Big, plain surfaces.** White cards with soft shadows and generous padding; text is near-black.
   Our glass is distinctive, but keep it to floating chrome (as now) and make sure content cards read
   as solid.
4. **Prices with anchoring.** Struck-through original price next to the real one, and a savings line.
5. **Progressive disclosure.** Each step shows only the next decision.
6. **Fewer stacked layers.** Our search screen shows a status strip, the form, an action bar and the
   tab bar at once; on a 6-inch screen a quarter of it is chrome. Hide the tab bar when an action bar is
   shown, and fold the server strip into the developer menu once the backend is chosen.

Things to avoid from what we saw:
- Pronto shows an internal hub id ("CLUSTER_MUMBAI SUBURBAN_265") as the address title; always show the
  customer's own words.
- Pronto's guest wall is a blank page with one button. When something needs a login, show the content
  and put the sign-in on the action.
- Snabbit's "Introducing Cart" tip blocks the checkout on the first visit. Explain inline instead.

## The partner app

Neither competitor's partner app is installed, but their customer apps tell us what they promise
professionals: police verification during onboarding, training, the mobility fee going 100% to the
expert, "familiar face every time" (repeat households), and early access to earned pay ("if I need it
before the month ends I can take it out").

Our partner app today: sign-in, jobs inbox (new, upcoming, past), accept or decline, visit screen with
directions and call, start with code, mark done, availability (days, hours, prices), earnings.

Improvements, most valuable first:

1. **Go online for Instant jobs.** A big online/offline switch on Jobs. While online, a new request
   arrives as a **full-screen offer with a countdown** (accept within 30 s) showing distance, payout
   and duration.
2. **"On my way" and arrival.** Buttons on the visit screen that the customer sees as status ("Asha is
   on the way, 12 min"), then "Arrived" before the code. Pronto's own notification example is exactly
   this.
3. **Task checklist during the visit**, from the service's included list, with optional before/after
   photos. It protects the professional in a dispute and shows the household what was done.
4. **Extend the visit.** "Add 15 minutes": the customer approves in their app and pays the difference.
5. **Earnings: today first, withdraw any time (simulated).** Today's total on the Jobs tab, a weekly
   chart, and a "Withdraw" action with a payout history. This is a recruiting point for Snabbit.
6. **Regular households.** "Priya booked you 4 times", and accepting repeat requests first.
7. **Onboarding and trust.** A profile checklist: ID, police verification status, training modules,
   photo. Customers see the verified badge.
8. **Safety and help.** An SOS action during a visit, and help for a specific job ("customer not
   home", "asked for extra work").
9. **Ratings and feedback** after each visit, both ways.
10. **Language and accessibility.** Kannada and Hindi, larger type, icon-led buttons, and voice-read
    job details; many partners use cheap phones on poor networks, so cache today's jobs offline.

## How to build it here

Everything below fits the current structure: rules and API in `core`, UI only from `designsystem`,
bottom sheets for anything that interrupts, two backends behind one contract.

### Phase 1: look and feel (app only, no server change)

| Item | Where |
|---|---|
| Illustration style and assets; `ServiceImage`, illustrated `MessageState` | `designsystem`, compose resources |
| Home screen: address header, hero, two entry tiles, service cards, trust strip | `shared/feature/home` (new), Search becomes the "Choose a professional" path |
| Service sheet: included / not included, and how the visit goes | `designsystem` `IncludedGrid` and `StepList`, data in `core` service catalogue |
| Tab bar hides on scroll and when an action bar shows | `BottomNavLayout` + a scroll connection |
| Checkout: policy with exact times, savings line, pay bar with method | `CancellationPolicy` already computes this; `ActionBar` gains a method slot |
| Partner: today's earnings on Jobs, weekly chart, illustrations | `partner/screens` |

### Phase 2: booking model (server and both backends)

| Item | Server (`maid-booking`) | App |
|---|---|---|
| Duration (45/60/90/120) and 15-minute starts | Slot model with a duration; overlap checks | `SlotRules`, fake server, profile and checkout |
| "Any expert, earliest" with auto-assignment | Assign the best-rated free professional | New quick-book flow |
| Instant (within ~30 min) | Professionals' online status; nearest free one | Partner online switch and offer screen |
| Saved addresses with a map pin; home profile | Address and home entities per customer | Address sheet, onboarding steps; map via a platform view in `designsystem/motion`-style expect/actual |
| Fees and tax in the price | Price breakdown in the booking response | Bill summary component |
| Reschedule | New endpoint, policy rules | Booking details action |
| Tip for the professional (simulated, 100% to them) | Tip on the booking, added to partner earnings | Tip chips at checkout or after the visit |

### Phase 3: relationship and trust

Favourites and "book again", on-the-way and arrival status (polling first, push later), task checklist
and photos, extend visit, ratings both ways, help and refund status, wallet and referral (simulated),
OTP sign-in and real accounts (which also fixes the privacy risks in [PRD.md](PRD.md)).

## Open decisions

1. Keep "choose a professional" as the main path, or lead with "any expert" like both competitors?
   (Recommendation: lead with "any expert, earliest", keep choice one tap away.)
2. Sell time or tasks? Both competitors sell time; Pronto adds single tasks. (Recommendation: time,
   with the included list per service; it's simpler to price and matches our hourly partner pay. Tasks
   can come later as add-ons.)
3. Add fees and tax as separate lines, or keep all-inclusive prices? (Recommendation: keep
   all-inclusive, it's a trust point, but show the breakdown on tap.)
4. Instant needs partners to go online and a dispatch rule on the server. Is that in scope for the
   next version?
