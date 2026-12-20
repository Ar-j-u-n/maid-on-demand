# Maid on Demand: product requirements

Status: v1 built as a demo (two apps and one service). Last updated 19 December 2026.

## The ecosystem

Maid on Demand matches households in Bengaluru with home professionals for one-hour visits. It is
three products that share one booking record:

| Product | Who uses it | What it is |
|---|---|---|
| **Maid on Demand** (customer app) | Households | Find a cleaner, cook or dishwasher, book a slot, pay, manage visits |
| **MoD Partner** (partner app) | Professionals | Accept work, run each visit, set hours and prices, see earnings |
| **maid-booking** (service) | Both apps | Slots, bookings, payments, refunds, the partner workflow |

The apps are separate installs with separate identities (different bundle ids, icons and names), built
from one codebase and one design system, so they look and behave like one family.

## Problem

- **Households** want help at a specific hour today or this week, at a known price, without phone calls
  or haggling. They need to know the person is coming and that nobody else will turn up.
- **Professionals** want steady work near home, control over their hours, and to know what they will
  earn before they say yes. They need proof that they did the visit, so a dispute doesn't cost them a
  day's pay.

## Goals for v1

1. A customer can go from opening the app to a paid booking in under a minute.
2. A professional sees a new request within 15 seconds and can accept it in one tap.
3. A visit can only start when the professional is at the door: the customer reads out a code.
4. No double bookings and no double charges, whatever the network does.
5. Both apps feel like the home-services apps customers already use (Pronto, Snabbit): flat white cards on
   light grey, a green brand header, drawn illustrations, motion that answers touch, bottom sheets instead of
   dialogs.

Not goals for v1: other cities, subscriptions or recurring visits, in-app chat, real payments, real
identity checks, ratings written by customers.

## Personas

- **Priya, 34, customer, Indiranagar.** Two working parents, one child. Books a cook on weekday
  evenings and a cleaner on Saturdays. Pays by UPI. Cares about punctuality and the price shown up front.
- **Asha, 41, professional, Indiranagar.** Nine years of cleaning work, an Android phone with a cheap
  data plan. Works mornings and evenings around her own family. Cares about travel time and when she
  gets paid.

## Customer app: requirements

| # | Requirement | Notes |
|---|---|---|
| C1 | Sign in with a mobile number and an SMS code | Indian format, 10 digits from 6 to 9; 6-digit code, 5 minutes, 5 tries, resend after 30 s. The demo code is 123456 and no SMS is sent. |
| C2 | Search by service, locality, date, time of day, rating and price | Today plus six days; slots on the hour, 7 AM to 9 PM IST; at least 30 minutes ahead |
| C3 | See professionals with their earliest open time | A long press on a card offers "Book earliest" |
| C4 | Pick a time on a professional's profile | Taken and past times are not offered. A busy-time surcharge shows on the time ("9:00 AM +₹20") and in the price |
| C5 | Review and pay with Money, UPI or card | Simulated only. Money can be chosen only when it covers the whole bill. The slot is held for 10 minutes while paying. The bill comes from the backend's quote: visit, surcharge, tip, the total with GST inside it, arrival time and refund deadlines |
| C5a | Add a tip | None, ₹20, ₹30 or ₹50 (the backend's options). All of it goes to the professional, with no GST or commission, and it is always refunded |
| C6 | Get a booking confirmation with a four-digit start code | The code is shown until the visit starts |
| C7 | See whether the professional has accepted | "Awaiting acceptance", then "Confirmed", then "In progress" and "Completed" |
| C8 | Get a full refund if the professional declines | Automatic; the booking shows "Declined" |
| C9 | Cancel before the visit starts | Refund by the rules the booking was made under (version 1: full 24 h or more ahead, half from 2 h, none later; the tip always comes back). The sheet shows the exact amount first |
| C10 | See upcoming and past bookings | A long press on a booking: view, show start code, book again |
| C12 | Money: an in-app balance | Add ₹100 to ₹10,000 with UPI or card (simulated); 5% bonus from ₹250, spent first, lasting 15 days. Every movement is listed. Reached from Account |
| C13 | Refunds to Money | A Money payment is refunded to Money. A card or UPI refund can go to Money instead (instant) or back to the card or UPI |
| C14 | Invite friends | A code after the first confirmed visit. A new customer using it gets ₹50; the friend gets ₹100 after that customer's first visit |
| C11 | Shortcuts from the tab bar | A long press on the floating bar: book cleaning, cooking or dishwashing |

## Partner app: requirements

| # | Requirement | Notes |
|---|---|---|
| P1 | Sign in with the registered mobile number and an SMS code | Unknown numbers are told so and get no code; suspended professionals are refused |
| P2 | Jobs inbox: New, Upcoming, Past | Refreshes every 15 seconds; the tab shows a count of new requests |
| P3 | Accept or decline a new request | Decline refunds the customer in full. A long press on a job offers both. |
| P4 | See what a job pays before accepting | Customer price and the professional's payout (price less a 20% commission) |
| P5 | Visit screen: customer name, address, time | Directions open the phone's maps app; "Call" opens the dialler |
| P6 | Start the visit with the customer's code | Allowed from 15 minutes before the start, or any time earlier once the professional has tapped "I've arrived". A wrong code says so and keeps the sheet open. |
| P7 | Mark the visit as done | Confirmed in a bottom sheet; the customer sees "Completed" |
| P8 | Availability: working days, hours and per-service prices | Prices from ₹100 to ₹5,000; at least one day and one service; saved to the server |
| P9 | Earnings for this week, this month or the last 30 days | Visits, gross, commission and payout, with a line per visit |

## Shared requirements

- **Visit lifecycle**, the same in both apps:

  ```
  Booked (paid) → Awaiting acceptance → Accepted → In progress (code entered) → Completed
                          ↘ Declined (refunded)       ↘ Cancelled by customer (refund by policy)
  ```

- **Times** are always shown in IST with "IST" after them, whatever the phone's time zone.
- **Money** is whole rupees in the interface. The service keeps exact amounts.
- **Reliability.** Every write carries an idempotency key, so retries never book or charge twice.
  Offline and slow networks show a banner and recover by themselves.
- **No dialogs.** Every confirmation, choice and form that interrupts a screen is a bottom sheet.
- **One design system.** Screens are built only from shared components (see
  [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md)); a screen never styles its own buttons, cards or text.

## Success measures

These are the numbers to track once the apps have real users; the demo does not collect them.

| Measure | Target |
|---|---|
| Search to paid booking (median) | under 60 s |
| Requests accepted within 10 minutes | 90% |
| Requests declined | under 10% |
| Visits started within 10 minutes of the booked time | 95% |
| Payment errors that charge twice | 0 |

## Risks and open questions

1. ~~Professionals' mobile numbers are public.~~ Resolved: the server shows a professional's number only to
   themselves and to admins.
2. **The start code is readable by anyone who has the booking id** while the server runs with
   `auth.enforce: false` (its default profile, kept for the web demo). With sign-in enforced, only the
   booking's customer, its professional and admins can read it. Production must enforce.
3. ~~No OTP on either sign-in.~~ Resolved: both apps sign in with an SMS code (simulated: no SMS is sent
   yet, so a real SMS provider is still needed).
4. **No timeout on acceptance.** A request nobody answers stays "Awaiting acceptance". Proposal: decline
   and refund automatically 30 minutes before the start, and offer the customer another professional.
5. **Payouts are simulated** ("paid weekly"). A real payout schedule needs a payments partner and KYC.

## Later

- Real SMS delivery for sign-in codes; payments through a real gateway.
- Push notifications for new requests and status changes (polling today).
- Automatic re-matching when a professional declines.
- Customer ratings after a completed visit; professional ratings of households.
- More cities, recurring bookings, and Kannada and Hindi.
