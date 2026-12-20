# Server-driven customer app: API contract

The customer app shows what the BFF (maid-booking) sends. Words, prices, ratings, photos, which services
exist, what goes with what, when Instant is open, how a bill adds up, which professional comes and whether
an address is good all come from the server. The app keeps:

- the layout and components (design system),
- the cart contents (service id and minutes) until the customer books,
- a handful of words for when the server can't be reached at all (`Can't reach the server`, `Try again`).

Every display string arrives ready to show: money as `₹47`, ratings as `4.9 (74.4k)`, times as `9:30 am`.
The app never formats or adds up money for display. Numbers that the app sends back (paise, minutes,
instants) travel next to the labels.

Image paths are relative to the server (`/media/task_mopping.jpg`); the app puts the server's base URL in
front. `/media/**` is public.

All endpoints below are JSON, under `/api/v1`. "Optional sign-in" means: works without a token, and adds the
customer's own data when a customer token is sent. Errors are RFC 7807 problems; every 401, 403 and 409 has a
stable `code`, a 400 about particular fields carries `errors: {field: message}`, and `detail` is always a sentence
the app can show as is. The app
decides what to do from the status, the `code` and the field names only, never from the wording, so the server can
reword (or translate) a message without breaking a client. A 409 `IDEMPOTENCY_IN_PROGRESS` means the first request
with that key is still running (retry it); `IDEMPOTENCY_CONFLICT` means the key was used for a different request.

## 1. Bootstrap (public)

`GET /app/bootstrap?app=customer`

```json
{
  "version": "2026-12-20.1",
  "copy": { "home.services.title": "All house help services", "...": "..." },
  "config": {
    "map": {
      "tileUrl": "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
      "attribution": "© OpenStreetMap contributors",
      "userAgent": "MaidOnDemandDemo/1.0 (demo app)",
      "minZoom": 5, "maxZoom": 19, "defaultZoom": 17,
      "fallback": { "lat": 12.9716, "lng": 77.5946 }
    },
    "cart": { "maxItems": 8, "maxMinutes": 240 }
  }
}
```

`copy` is the whole word list of the customer app, read from
`src/main/resources/content/copy/customer.en.json` on the server. Placeholders are `{name}` style; the app
fills them with values the server sent elsewhere (never with its own arithmetic). The app caches the last
bootstrap and uses it until a newer one arrives.

## 2. Catalogue (public)

`GET /catalogue?city=bengaluru`

```json
{
  "city": "bengaluru",
  "categories": [ { "id": "cleaning", "name": "Cleaning" } ],
  "services": [
    {
      "id": "sweeping-mopping",
      "name": "Sweeping & Mopping",
      "category": "cleaning",
      "image": "/media/task_mopping.jpg",
      "badge": null,
      "ratingLabel": "4.8 (2.1k)",
      "fromPriceLabel": "₹47",
      "fromMrpLabel": "₹125",
      "defaultMinutes": 30,
      "durations": [
        { "minutes": 30, "label": "30 mins", "priceLabel": "₹47", "mrpLabel": "₹125" },
        { "minutes": 60, "label": "60 mins", "priceLabel": "₹79", "mrpLabel": "₹250" }
      ],
      "summary": "Floors of the rooms you choose, swept and mopped.",
      "included": ["Sweeping and mopping floors of the rooms you choose"],
      "excluded": ["Balcony or outdoor floors"],
      "steps": [ { "title": "Plan the work", "body": "Your professional agrees what to do first." } ],
      "faqs": [ { "question": "Do I need to provide supplies?", "answer": "..." } ],
      "pairsWith": ["utensils", "bathroom-cleaning", "dusting-wiping"]
    }
  ]
}
```

At least 16 services across cleaning, kitchen, laundry, home help and care. `pairsWith` is the
"Frequently added together" list, in order. Prices may differ by city. The app caches the catalogue per city
so the home grid and service pages open with no loading.

## 3. Home (optional sign-in)

`GET /app/home?city=bengaluru&addressId=a-123`

```json
{
  "header": { "title": "Home", "subtitle": "Flat 3, 7 Lake View Road, Adyar, Chennai" },
  "wallet": { "badge": null },
  "gift": { "badge": "₹100" },
  "hero": { "title": "One professional, 19 home services", "image": "/media/hero_help.jpg" },
  "instant": { "available": true, "title": "Get Instant Service", "caption": "At your door in about 20 min" },
  "schedule": { "title": "Schedule for later", "action": "Pick a slot" },
  "sections": [
    { "title": "All house help services", "subtitle": "Add tasks, then book now or for later",
      "serviceIds": ["sweeping-mopping", "..."] }
  ],
  "notice": null,
  "signOff": { "wordmark": "Maid on Demand" }
}
```

- `wallet.badge` is the Money balance when it is above zero, else null (the app then shows only the icon).
- `gift.badge` is what a customer earns for inviting a friend (from the wallet rules).
- `instant.available` is false outside service hours or when nobody is free; `caption` then says why
  (`Back at 7 am`, `Everyone is busy right now`).
- `notice` is set when the city has no professionals yet:
  `{ "title": "We're not in Jaipur yet", "body": "...", "action": "Notify me" }`; `sections` is then empty.

## 4. Places

`POST /places/resolve` (public): what the device's geocoder found under the map pin.

```json
{ "lat": 13.01, "lng": 80.25, "street": "7 Lake View Road", "area": "Adyar",
  "city": "Chennai", "pincode": "600020" }
```

returns

```json
{ "area": "Adyar", "street": "7 Lake View Road", "cityId": "chennai", "cityName": "Chennai",
  "pincode": "600020", "lat": 13.01, "lng": 80.25, "served": true,
  "title": "Adyar", "subtitle": "7 Lake View Road, Adyar, Chennai 600020", "notice": null }
```

If no city matches, `cityId` is null and `notice` says so. Saved addresses (`/me/addresses`) gain
`title` and `subtitle`, ready to show. A bad address is refused with 400 and `errors` per field
(`house`, `street`, `area`, `city`, `pincode`).

## 5. Cart

The app keeps the cart as `items: [{ serviceId, minutes }]`.

`POST /cart/quote` (optional sign-in)

```json
{ "city": "bengaluru", "items": [ { "serviceId": "sweeping-mopping", "minutes": 30 } ],
  "mode": "INSTANT", "start": null, "tip": 0 }
```

returns

```json
{
  "summary": { "title": "1 service", "subtitle": "Sweeping & Mopping", "durationLabel": "30 mins",
               "totalMinutes": 30 },
  "items": [ { "serviceId": "sweeping-mopping", "name": "Sweeping & Mopping", "image": "/media/...",
               "minutes": 30, "minutesLabel": "30 mins", "priceLabel": "₹47", "mrpLabel": "₹125",
               "canAdd": true, "canRemove": true } ],
  "lines": [ { "label": "Item total", "value": "₹47", "strike": "₹125" },
             { "label": "Professional service fee", "value": "₹5" },
             { "label": "GST & service fees", "value": "₹2.62", "info": "..." } ],
  "total": { "label": "To pay", "value": "₹54.62", "paise": 5462 },
  "savings": "₹78 saved on the total!",
  "tips": { "title": "Say thanks with a tip", "subtitle": "All of the tip goes to your professional",
            "options": [ { "amount": 20, "label": "₹20" }, { "amount": 30, "label": "₹30", "tag": "Popular" } ] },
  "about": { "title": "About your service", "caption": "3 inclusions, 5 exclusions" },
  "problem": null
}
```

`canAdd`/`canRemove` say whether the + and − of each item's stepper (the next/previous duration) work.
`problem` is a sentence when the cart can't be booked as it is (too long, no single professional does all
of it in this city); the app shows it and disables booking.

`boostPaise` is set when nobody is free at the quoted time in their usual hours and the price includes a boost
(also a *Boost* line, with the reason as `info`); the app then books with `"boost": true`.

`POST /cart/slots` (optional sign-in): `{ "city", "area", "items" }` returns

```json
{
  "instant": { "available": false, "title": "Get Instant Service", "caption": "Back at 7 am" },
  "notice": "All our professionals are busy right now. Please schedule this booking for later.",
  "days": [ { "date": "2026-12-21", "label": "Tomorrow",
              "periods": [ { "id": "morning", "label": "Morning",
                             "slots": [ { "start": "2026-12-21T03:30:00Z", "label": "9:00 am",
                                          "tag": "+₹20" } ] } ] } ],
  "note": "Professionals arrive within 30 minutes of the time you choose.",
  "boostNote": null
}
```

Only times when at least one professional who can do every item is free are listed. A time only someone open to
boosts can take (outside everyone's usual hours) has the tag `"Boost +₹100"`, and `boostNote` explains it; the app
shows it under the times. `instant.boosted` is true when Instant would need the boost (its caption says so).

`POST /cart/bookings` (customer): `{ "addressId", "city", "items", "mode", "start", "tip", "boost" }` with an
`Idempotency-Key` header. The server picks the professional (free for the whole visit, has every skill the
items need, in the city, same area first, then rating) and returns the usual booking response. The
customer then pays with `POST /bookings/{id}/payments` as today. 409 `NO_PROFESSIONAL` when nobody is
free any more; 409 `BOOST_NEEDED` when only a boost would find someone and `boost` isn't true (the app re-quotes,
shows the boost, and paying again agrees to it). A booking's visit carries `boost`, shown on the receipt.

## 6. Bookings for display

Booking responses gain:

- `tasks: [{ serviceId, name, minutes }]`,
- `display: { title, subtitle, whenLabel, statusLabel, image, reference, note }`, e.g.
  `"Sweeping & Mopping + 1 more"`, `"Priya S · 60 mins"`, `"Tomorrow, 9:00 am"`, `"Confirmed"`, `"#EBBF98F0"`.
  `reference` is the only way a booking is named to people: My Bookings shows no id at all, the booking page
  shows the reference once, and the admin portal shows the same code (`reference` on admin booking rows and on
  audit lines about a booking) and finds a booking by it. Clients never shorten or format `id` themselves.
  `note` is the server's sentence for something that happened to the booking, or null: "Asha couldn't take
  it, so we've asked Lakshmi. You don't need to do anything." after a hand-on, or "No professional was free
  to take it, so you've been refunded in full." when it was withdrawn. The app shows it in place of its own
  waiting or declined words.

- `cancel: { allowed, reason }`: whether the customer can cancel it now, decided by running the server's own
  cancel rule (so the button and the cancel call can never disagree). `reason` is a 409 code when refused, such
  as `ALREADY_CANCELLED`, `ALREADY_STARTED` or `HOLD_EXPIRED`. The app shows *Cancel* only when `allowed` is true.

Money on a booking (`activeTotal`, each visit's `price`, `surcharge`, `tip`, payment `amount`, `totalRefunded`) is
rupees with paise, e.g. `54.60` for a cart total with GST. The app keeps these exactly, in paise, and shows them to
the paisa: a receipt never reads ₹55 for a ₹54.60 charge.

- `occurrences[].photos: { before: [Photo], after: [Photo], minBefore, minAfter, maxPerKind }`, with
  `Photo = { id, kind: BEFORE|AFTER, url, takenAt, width, height, stamp }`: the professional's before and after
  photos of each visit. `url` is a signed server path that lasts minutes, so the app puts its server address in
  front (`image()`) and never stores it. `stamp` (when, where the phone was, whether that was simulated or far
  from the address, which phone) is filled for admins only. The booking page shows a *Photos of the visit* card
  (`booking.photos.*` words) once there is a photo: the shown visit's, or the latest visit's that has some.

Partner jobs gain the same `tasks` list and their visit's `photos` (the professional's own); a job's `price` and
`payout` are kept to the paisa in the same way.

Screens showing bookings reload when `GET /events` says one changed (`booking` events carry the id only), so
the customer sees "Confirmed" the moment the professional accepts, without pulling to refresh.

## 7. Notes from the server (as built)

The shapes above are as implemented. Details the contract left open:

- **Errors for the cart.** A bad line is a 400 with `errors` keyed by line: `items` (empty cart),
  `items[0].serviceId` (unknown service, or the same service twice), `items[0].minutes` (a length the service doesn't
  offer). Too many services or minutes come back as `problem` on the quote and as `errors.items` on booking.
- **Booking errors.** `errors.addressId` (missing, or an address outside our cities), `errors.city` (the address is
  in another city), `errors.start` (too soon, beyond the booking window, or not ending within service hours);
  409 `NO_PROFESSIONAL` (nobody free or nobody with every skill); 409 `INSTANT_UNAVAILABLE` (Instant outside service
  hours). `Idempotency-Key` is optional but recommended.
- **The bill.** Cart prices are before GST; GST (5% in the current rules) is charged on the item total, the
  professional service fee and any busy-time surcharge, and shown as *GST & service fees* (₹47 + ₹5 → ₹2.60, total
  ₹54.60). The tip comes last, as a *Tip* line, outside GST.
- **Instant.** The visit starts when the professional arrives: now rounded up to 5 minutes plus the arrival window.
  Closed captions are `Back at 7 am` (before opening), `Back at 7 am tomorrow` (after closing) or
  `Too long to finish by 9 pm today`; busy is `Everyone is busy right now`.
- **Places.** `notice` is a sentence (or null), not an object.
- **Addresses** also take and return `name`, the customer's own name for an OTHER address, which becomes its `title`.
- **Optional sign-in** ignores a token that is no longer valid instead of answering 401. On `/app/home`, `addressId`
  is used only with a customer's token (signed out, the header comes from `city`).
- **`version`** is a 16-character hash of `copy` and `config`, not a date.
