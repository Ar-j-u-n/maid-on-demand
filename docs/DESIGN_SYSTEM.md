# Maid on Demand design system

The customer app, the partner app and the admin portal are built from one module, `designsystem`
(package `com.maidondemand.design`). This page says what is in it, when to use each piece, and the
rules that keep the two apps consistent. To see every component live, open **Profile → Design system** in the
customer app (**Account → Design system** in the partner app).

## Rules

1. **Screens compose; they don't style.** A screen arranges design-system components and passes them
   data. It does not draw its own buttons, cards, chips or text styles, and it does not import
   `androidx.compose.material3` components. If a screen needs something new, add it here (with a
   catalogue entry) so both apps get it.
2. **Bottom sheets, never dialogs.** Confirmations use `ConfirmSheet`, choices use `ActionSheet`, and
   short forms (a code, a server address) use `AppBottomSheet`, and a change that needs input and may be refused
   (a reason, an amount) uses `FormSheet`. Nothing uses `AlertDialog`. On a wide window a sheet is a centred
   panel along the bottom. Wherever two buttons go together (a sheet, a notice, an empty state) they are a
   `ButtonPair`, side by side, never stacked.
3. **Flat white on light grey.** Content sits on white cards (`Modifier.flat`) on the grey page; green is for the
   brand header, the one main button and what is chosen. Glass is only for the sign-in screen, over video. See [Materials](#materials).
4. **Every tappable thing answers the finger.** Use `Modifier.pressable` (or a component that does), so
   it squishes under touch. Long press is a shortcut to a sheet, never the only way to do something.
5. **Tokens only.** Colours from `Palette`, gaps from `Spacing`, corners from `Radius`, timings from
   `Motion`. No raw `dp` gaps or hex colours in screens.

## Materials

The look follows the home-services apps customers already use (Pronto, Snabbit): flat, bright and quick to scan.
Our own name, colours and illustrations; their layouts and patterns.

| Material | Where | How it's drawn |
|---|---|---|
| **Flat** (`Modifier.flat`) | Cards, chips, tiles, fields, bars | White with a hairline edge on the grey page. Selected turns mint with a leaf edge. |
| **Well** (`Modifier.well`) | Behind an illustration or an icon inside a card | A soft grey fill |
| **Brand** (`BrandHeader`) | The top of Home, Money and the profile | Solid leaf (the profile uses the darker `LeafNight`), white text, running under the status bar with light status icons |
| **Glass** (`Modifier.glass`, dark tone) | Sign-in only: the form panel and quiet buttons over the moving backdrop | Refracts and blurs the video ([Haze](https://github.com/chrisbanes/haze) `haze-glass`) |

Illustrations (`Art`, `ArtKind`) are drawn in code: cleaning, cooking, dishes, a calendar, a wallet, a home and a
gift, each a small still life in the brand's greens with one warm accent. They sit on a grey well in tiles, and
on a mint disc when the background is leaf.

## Tokens

**Colour** (`Palette`). White pages and one bright green, after Pronto; dark ink for the selected tab, after Snabbit.

| Token | Value | Use |
|---|---|---|
| Leaf | `#0D8F4F` | The home header, the main button, selected states |
| LeafDeep | `#086B3A` | Text on mint, figures, the partner app icon |
| Mint | `#E7F5EC` | Selected cards and chips, small buttons |
| Marigold / MarigoldSoft | `#F5A623` / `#FFF3DC` | Ratings, warnings, "new" badges |
| Offer / OfferSoft | `#1D4ED8` / `#EDF2FE` | Money offers, bonus badges, information notices |
| Ink / Muted | `#1C1F23` / `#6B7078` | Text, the selected tab's capsule; secondary text |
| Canvas / Well / Line | `#FFFFFF` / `#F0F1F3` / `#E8EAED` | Page background, behind a loading photo, hairlines |
| Danger / DangerSoft | `#C62828` / `#FDECEA` | Destructive actions, errors, "not included" |

**Space** (`Spacing`): 2, 4, 8, 12, 16, 24, 32 dp (`xxs` to `xxl`). Screens have a 16 dp margin
(`Spacing.screen`).

**Corners** (`Radius`): 10 (chips, slots, small buttons), 12 (buttons, fields), 16 (cards, tiles), 24 (sheets).
Segmented controls and tags are fully round.

**Type.** Lexend (SIL Open Font Licence, `designsystem/LEXEND_OFL.txt`) at 400, 500, 600 and 700, bundled as
Compose resources, in every app and the portal. Material 3 roles with our own sizes (`MaidTheme.typography`).
Prices and times use tabular figures (`Numeric`) so columns line up. No all-caps labels anywhere.

**Pictures.** Real photographs (`ArtKind`, `Art`): free-licence Unsplash photos in
`designsystem/src/commonMain/composeResources/drawable/`, credited in [IMAGE_CREDITS.md](IMAGE_CREDITS.md). One
exception, asked for by the product owner: `HelperIllustration`, our own drawing of a smiling professional with a
spray bottle, mop and bucket, on the home page's green top. Add no other drawings.

**Motion** (`Motion`): `quick` 140 ms, `standard` 240 ms, `slow` 420 ms. Things a finger moves use
springs (`press()`, `settle()`); things the app moves use `fade()`. Pressed elements scale to 0.965.

## Components

| Group | Component | Use it for |
|---|---|---|
| **Frame** | `AppScaffold` | Every screen: the grey page, a top bar and an optional action bar |
| | `AppTopBar` | White bar with a back arrow, the title (and a small line over it, e.g. "Selected location"), actions |
| | `BrandHeader` | The green header of a main place: a large title (tap to change, e.g. the area), a line under it, round buttons or an avatar, and optional rows inside the green |
| | `StatusBarScrim` | The default top of a screen without a top bar |
| | `BottomNavLayout` + `BottomNav` | The tabs: flat white along the bottom, the chosen one in a mint pill with icon and label (more than three tabs stack the label under the icon). Badges; a long press opens shortcuts. |
| | `ActionBar` | The screen's one main action in a white panel along the bottom, with the amount on the left or a line above |
| **Text** | `HeroHeader`, `SectionTitle`, `BodyText`, `Caption` | Headings and copy. `HeroHeader(centered = true)` for a moment like "You're booked"; `BodyText(onDark = true)` over video. |
| | `InfoRow`, `PriceLine`, `NavRow`, `Hairline` | Label and value rows, price breakdowns, rows that open something |
| **Actions** | `AppButton` (`Primary`, `Secondary`, `Destructive`, `DestructivePrimary`, `Quiet`) | Buttons. One `Primary` per view. A 12 dp rounded rectangle, at least 52 dp tall; a long label wraps to two lines instead of being cut off. |
| | `ButtonPair` | Two buttons side by side: outlined secondary (leaf edge, leaf text) on the left, filled primary (leaf, white text; red when `destructive`) on the right, equal widths and heights. The only way two buttons appear together. |
| | `SmallButton` | "Add", "Update", "Change" inside a row or card |
| | `IconAction`, `TextAction` | A round icon button (white, or translucent on the green header); an inline text link |
| **Cards** | `SurfaceCard` | A white group of content, optionally tappable and long-pressable |
| | `SummaryCard` | A booking, a job or a professional: avatar, title, meta, subtitle, amount, footer |
| | `SelectableCard` | One of a few choices (service, payment method, working day) |
| | `DateTile`, `StatTile` | A day in a date strip; a number with a label (earnings) |
| | `StatStrip`, `Stat` | A period's figures (earned, visits, tips) in equal columns in one card, with an optional footnote; one line instead when there is nothing to count |
| | `CodeDisplay`, `SuccessMark`, `Avatar`, `RatingBadge` | The start code, the "done" mark, initials (or a person on a white disc), star rating |
| | `GlassPanel` | Live glass holding a form, as on the login screen |
| **Shop** | `ServiceTile`, `PriceTag` | A service in the home grid (art on a well, name, price, rating tag); a price with an optional struck price |
| | `PromoBanner` (`BannerTint`) | A wide banner with art: the brand's promise, a Money offer |
| | `OptionCard` | One length or package with **Add** that becomes **Added** |
| | `ProcessStep`, `CheckLine`, `BulletLine`, `FaqItem` | How a visit goes; included and excluded; policy points; a question that opens |
| | `CollapsibleList` | Bullet lines that show the first two and fold the rest behind "View more (+n)" |
| | `SignOffWordmark` | The brand name, large and greyed out, where a long page ends |
| | `SlotChip`, `TipChip` | A start time with its extra charge; a tip amount, one marked "Popular" |
| | `ActionRow` | A cart row: icon, title, line, and a small button or a chevron |
| | `TimelineStep`, `FeatureBadge`, `ArtState` | A numbered step joined by dots; a benefit as icon and two words; an illustrated empty state |
| | `Art` (`ArtKind`) | The illustrations |
| **Money** | `HeroAmountCard` | The one amount that leads a screen: a white card with the figure large in leaf |
| | `GiftCardPromo` | Gift cards offered: a drawn leaf gift card with a marigold ribbon, a line on what it does, then the actions |
| | `AmountChip` | An amount to pick in a white box, with what it earns in a blue tag on its edge ("₹500", "+₹25") |
| | `LedgerRow` | A line of a statement: what moved, when, the signed amount and its bucket |
| | `ShortcutTile` | A square shortcut to a main place of an account (icon, label, a live figure as a tag) |
| | `IconLine`, `CopyableCode` | One point of an explanation with its icon; a code to pass on with one action beside it |
| **Input** | `AppTextField` (`FieldKind`) | Text fields with the right keyboard, prefix, error and help |
| | `ChoiceChip`, `ChipGroup`, `ScrollingRow` | Filters and time slots |
| | `SegmentedControl` (`SegmentStyle`) | Two to four options: a dark thumb to switch views (Upcoming / Previous), leaf with icons to pick a value (Morning / Afternoon / Evening) |
| | `ToggleRow`, `Stepper`, `CodeInput` | On/off settings (the whole row is the switch, read out with its title); a number in steps (prices); a code of any length (the boxes share the width, so six fit a small phone) |
| | `SignInCodeEntry` | The code step of sign-in in both apps: code boxes that check themselves on the last digit, **Continue**, **Resend code** with its countdown, **Change number** |
| **Feedback** | `Notice` (`Tone`) | A message inside the page: what happened and what to do |
| | `Pill` | A short status ("Awaiting acceptance", "New request") |
| | `StatusStrip` | A strip under the status bar: offline, simulations on, which server |
| | `LoadingState`, `FailedState`, `MessageState`, `ProgressStrip` | Whole-screen loading, failure with retry, empty states, and a thin progress line |
| **Sheets** | `ConfirmSheet` | "Are you sure?" with one confirm and one dismiss action, and optionally a choice that goes with it (`content`, e.g. where a refund goes) |
| | `ActionSheet` (`SheetAction`) | A list of actions, e.g. after a long press |
| | `DeletionSheet` | Deleting an account, for every app: what blocks it (then only Close), what is removed and kept, and a field for the confirm word before the red button turns on |
| | `FormSheet` | A change that takes input (a reason, an amount, a profile) and may be refused: it stays open while sending, shows the server's refusal inside, and closes only on success |
| | `AppBottomSheet` | Anything else that interrupts: a short form, a detail, the schedule. Tall content scrolls inside. |
| | `UpdateSheet` | A newer release is out and this one still works (a soft update): the version, what's new, and Later / Update as a `ButtonPair`. Swiping it away counts as Later |
| | `AppVersionRow` | Profile's "App version 1.0 (1)" with "Check for updates", and how the check went |
| **Pages** | `UpdateRequiredPage` | This release no longer works (a hard update): a full-screen page over the whole app with only Update; back does nothing |
| **Workspace** (wide screens, the admin portal) | `WorkspaceLayout` + `SideNav` | A dark side navigation with the brand, sections (with badges), who is signed in and a footer; the page fills the rest |
| | `PageHeader` | A white header for a page: a back arrow, the title, a line under it and actions on the right |
| | `SearchField` | A full-width search box with a clear button; search runs as you type |
| | `DataTable` (`TableColumn`, `TableCell`) | Rows of records with weighted columns, numbers aligned right, a second line per cell, status pills (`tone`) and tappable rows |
| | `FigureTile`, `ActivityRow` | A count that opens its list; a line of the activity log with a coloured dot, who and when |
| **Motion** | `MotionLogin`, `MotionScreen`, `MotionBackground` | The sign-in screen: a looping video, or the drawn `SudsScene` when there is none. Scrolls and lifts the form above the keyboard on small phones |
| | `LoopingVideo` | Muted, looping, cropped to fill (ExoPlayer on Android, AVPlayer on iOS; the web shows the drawn scene) |
| **Glue** | `Modifier.pressable`, `Modifier.flat`, `Modifier.well`, `AppIcons`, `MaidTheme` | Touch feedback and haptics; the surfaces; the icon set; the theme |

## Interaction

- **Press.** Scale to 0.965 with a bouncy spring; no ripple.
- **Long press.** A haptic tick, then an `ActionSheet`. Used on the tab bar (shortcuts), customer
  bookings (view, start code, book again), results (book earliest) and partner jobs (accept, decline).
  Every long-press action is also reachable by a normal tap somewhere.
- **Status bar.** Dark icons on light screens; `BrandHeader` and `PhotoHero` switch them to light while shown.
- **Accessibility.** Tappable components set a semantic role and click labels, including the long-press
  label ("Quick actions", "Shortcuts"). Icons that carry meaning have content descriptions.

## Sign-in

`MotionLogin` is the sign-in page of every client: white, with `PhotoMosaic` at the top (two rows of task
photos drifting slowly in opposite directions, the one moving thing on the screen), the brand in green, a
one-line title and the form. Its `videoUri` parameter is no longer used.

## New in the redesign

| Component | What it is |
|---|---|
| `BottomNav` | Snabbit's floating pill: white, rounded, the selected tab a dark capsule. Home, My Bookings, Profile in the customer app |
| `HeaderChip` | A white pill on the green header, e.g. the Money balance |
| `PhotoHero` | A detail page's top: a photo from edge to edge with a round back button |
| `PhotoMosaic` | The drifting photo rows on the sign-in page |
| `SearchableChoice` / `Choice` | One of many (a city of 30): a search box over chips that narrow |
| `PictureChoice` | One picture of several (a service's photo in the admin catalogue): labelled square thumbnails |
| `PromoBanner` | Rebuilt: white, a photo filling the right; the text sets the height |
| `ArtState` | A photo empty state; scrolls rather than squeezing its button |

## Adding a component

1. Check the table above; most needs are a parameter on something that exists.
2. Build it from tokens and `pressable`, in the right file under `components/`.
3. Add it to `ComponentCatalogue` with a working example.
4. Use it in both apps where it applies.

## Shop components (server-driven)

| Component | Use |
|---|---|
| `RemoteImages` / `RemoteImage` | Set up and show pictures from the server; grey with a sheen while loading |
| `Skeleton`, `Modifier.shimmer()` | Stand-ins for content that hasn't arrived |
| `MapPicker` | Drag the map under a fixed pin (OpenStreetMap-style tiles) |
| `TrackingMap` | Home and professional pins, framed to fit both; follows the professional |
| `HomeHero`, `HeaderButton`, `OfferCard` | The green top of Home: address, wallet/gift/profile, Instant and Schedule |
| `SectionHeading` | Big title with a quiet line under it |
| `TaskTile`, `RatingTag` | A task in the home grid, with + or a "− 30 +" stepper |
| `CartBar` | The cart, floating over the bottom of a page |
| `RemotePhotoHero` | The top of a service page |
| `DurationCard`, `PairCard` | Lengths to choose; "Frequently added together" |
| `CartLine`, `InfoCard`, `BillCard`, `CheckoutBar` | The cart page |

All take plain values; every word comes from the caller (the server's copy).

## Added in step 8

- `StarRatingInput`: five stars to tap, 1 to 5, each a 48 dp target read out as "3 of 5"; used for rating a visit
  and a household.
- `DocumentPhoto`: a private picture the app holds as bytes (never a public address), shown whole in a fixed frame,
  with the loading sheen until it arrives and an optional corner tag such as "Demo"; used for a professional's ID photo
  in the partner app and the portal.

- `MobileNumberField`: the sign-in number field of both apps. On Android the first tap while it is empty opens
  Google's Phone Number Hint (the phone's own numbers; no permission, no Google sign-in), and autofill is told it is a
  phone number, so iPhone offers it above the keyboard. The tenth digit, typed or picked, sends the code.

All three have entries in the component catalogue. Everything else in step 8 reuses existing components.

## After step 8

- `HelperIllustration`: the drawing on the home page's green top, made from plain shapes in our colours (no image
  file), decorative so screen readers skip it. `HomeHero` shows it beside the headline in place of a photo, and the
  server's home `hero` is now just the headline ("One professional, multiple home services").
- The home page no longer shows a "Set your location" card when no address is chosen; the address at the top of
  the green header is the one place to choose it.
- `PullToRefresh` (with `PullableFill` for a still page such as an empty list): pull a page down to load it again,
  a green spinner on a white disc. It is the one way to refresh a page; neither app has a refresh button. Customer
  app: Home, My Bookings, a booking's page, Money, Pass and Help. Partner app: Jobs and a visit's page. A pull is
  skipped while a cancel or a visit action is waiting for its answer. The spinner shows only for a pull; reloads
  the app does by itself (coming back to a tab, live updates, the partner app's regular check) stay quiet.
- Loading shapes: `ServiceGridSkeleton` (the home services grid), `BookingListSkeleton` (My Bookings and the
  partner's Jobs) and `DetailSkeleton` (a booking's page and the partner's visit page), built from `Skeleton`.
  The home headline shows two light bars on the green while it loads. A detail page always opens on its loading
  shape and then shows the booking as it is now; it never shows the list's saved copy first (that copy is used
  only when the phone is offline).
- `SlotGrid`: start times in even columns, four across on a phone. Used by the "Schedule for later" page, which
  replaced the time sheet: Home's "Schedule for later" and the cart's time buttons open it as a page.
- `PageMotion`: page changes in both apps. A new page slides in from the right; going back slides it out to the
  right, for the back button and the back gesture alike (never the system's shrinking card). Tabs cross-fade.
- The sign-in photos grow into the spare height on tall phones, so no empty band opens between them and the
  brand.

## Steps and journeys

- `StepProgress(current, total, label)`: "Step 2 of 3" over one short bar per step, green up to the current one.
  Screen readers hear "Step 2 of 3, Hours" as a progress value. Used at the top of every page of a flow in steps:
  every page of the partner's availability steps (4 steps, when setting up and when changing) and the application
  (6 steps).
- `StepPager(step, onBack)`: shows one step at a time. Moving on slides the new step in from the right; going back
  slides it in from the left. `onBack` also answers the system back gesture, so back means the previous step, not
  leaving the page. A step that has one choice to make (the hours) moves on by itself a moment after it is made;
  steps with several choices have Back and Next side by side in the `ActionBar` (`secondaryLabel`), "Save" on the
  last step.
- `JourneyTracker(steps, current, words)`: where a visit is, as a row of dots joined by a line: done steps are leaf
  green with a tick, the current one is ringed, steps to come are grey. Each step can show a time under it. Five
  steps fit a small phone (labels wrap to two lines). Each step is read out with its state ("On the way, now,
  9:40 AM"); `JourneyWords` sets the state words. The words of the steps come from the caller, so the customer's
  booking page and the partner's visit page share it.
- Partner Availability is a summary of four rows (working days, hours, what you offer, your prices) and the boost
  switch. Each step is one short page that fits a phone: days as chips, hours as two chip rows, the services as
  chips, then a price stepper for each chosen service only. A row opens the steps at its own with "Step n of 4"
  on top: Next walks on to the prices and saves there, Back walks back and, on the step the row opened, reads
  Cancel and leaves without saving; Save in the top bar saves early once something changed. With no schedule yet
  (no days or no services) the page walks through all four steps from the first.

All three have entries in the component catalogue (Steps and journeys).

## Live visits

- `LiveVisitBar(title, subtitle, name, more, onClick)`: the visit in motion, floating over the bottom of Home in
  ink with the professional's initial and a green "live" dot. When the cart bar shows too, both stack, slim, the
  live bar above. `more` is a short pill ("+1 more") when several visits are live. Tapping opens that booking.
- `TrackingMap(home, professional, tileUrl, attribution)`: a still map (no dragging) with the home and the
  professional's pin, framed to fit both at a sensible zoom; the professional's pin glides to each new point. It
  uses the same tiles and attribution as `MapPicker` (`MapConfig` from the server) and shares its tile drawing
  (`MapTiles`, `MapAttribution`), so both maps look and load alike. `description` is what screen readers hear.
- On the booking page the customer app puts the server's title and subtitle, the `TrackingMap` (only while the
  professional is on the way with a fresh point; otherwise a line saying the location isn't showing) and the
  `JourneyTracker` in one card at the top. The map refreshes every `refreshSeconds` only while the page is on
  screen and the professional is on the way.

Both have entries in the component catalogue (Live visits).
- `LiveStatusLine`: one line with a pulsing green dot while something is live (the partner sharing their location on the way), a grey dot and the reason when it isn't.

## Choosing a professional

A second way to book, beside the cart: the customer searches, compares and picks the professional themselves
(Home: **Choose your professional**; a service page: **See all professionals**). Search, results, the profile and
review and pay are built from these and the components above (`ChoiceChip`, `SegmentedControl`, `SlotGrid`,
`BillCard`, `TipChip`, `AppTextField`, `MobileNumberField`, `Notice`).

- `ProfessionalCard(name, ratingText, reviewCount, price, earliest, onClick, place, priceCaption, more)`: one
  professional in the results: initials, name, rating with reviews, where they're from, the price on the right, and
  under a hairline the first time that suits in green with how many more. The whole card opens the profile.
- `ProfileHeader(name, ratingText, reviewCount, place, facts)`: the top of a profile: large initials, name, rating,
  place, and up to three `StatTile`s side by side ("8 yrs" / "Experience").
- `ProfessionalListSkeleton(rows)`: the results' shape while they load, in `Skeletons.kt`.

All three have entries in the component catalogue (Choosing a professional).

## Paying (simulated card and UPI)

The card and UPI pages that open from the cart and from review and pay when the customer pays by card or UPI. No
payment SDK and no camera: a card is accepted only if it is one of the published test cards (4242 4242 4242 4242
goes through, 4000 0000 0000 0002 is declined), and only its demo token is sent. Any other number is refused and
cleared; nothing typed is saved. UPI takes the demo UPI id or "a UPI app" and then waits for approval, which the
demo gives by itself; there is never a UPI PIN field. In `Payment.kt`:

- `PaymentCardPreview(number, expiry, name, tag, nameHint, expiryHint)`: a card drawn from what's typed (digits
  only), dots for digits still to come, a tag in the corner ("Test card"). Decorative for screen readers.
- `CardNumberField`, `CardExpiryField`, `CardCodeField`, `CardNameField`, `UpiIdField`: `AppTextField` with the
  payment `FieldKind`s (`CardNumber` grouped in fours, `CardExpiry` as MM/YY, `CardCode` as dots, `CardName` in
  capitals, `PaymentId` with the email keyboard). Autocorrect and suggestions are off on all of them.
- `TestCardRow(number, caption, actionLabel, onClick)`: one test card, what it does, and a button that fills the form.
- `ScanViewfinder(scanning, description) { card }`: the simulated scan: a dark frame with corner marks around the
  drawn card and a line sweeping over it while scanning; the line stays still with reduced motion
  (`prefersReducedMotion()`, in `motion/ReduceMotion.kt`).
- `CountdownRing(fraction, text, caption, size)`: time left as a ring that empties ("4:52", "Request expires in"),
  read as one line by screen readers.

New icons: `AppIcons.Scan`, `AppIcons.PaymentCard`. All have entries in the component catalogue (Paying (simulated)).

## App updates

The server says, per app and platform, the latest release and the oldest one that still works
(`GET /api/v1/app/version`). Below the latest is a soft update, below the oldest that works a hard one. In `Updates.kt`:

- `UpdateSheet(title, message, laterLabel, updateLabel, onLater, onUpdate, notesTitle, notes)`: the soft update, a
  bottom sheet (never a dialog). Later is remembered for that release, so the sheet comes back only for a newer one.
- `UpdateRequiredPage(title, message, updateLabel, onUpdate, notesTitle, notes, onBack)`: the hard update, drawn
  over the whole app. It swallows back (a null `onBack`); the only way on is the store. A page that only pretends (the
  catalogue, the developer menu's pretend update) passes `onBack` so it can be left.
- `AppVersionRow(title, version, checkLabel, onCheck, status)`: Profile's "App version", the build ("Version 1.0 (1)")
  and "Check for updates"; the outcome goes under the version ("You're on the latest version."). An `ActionRow`.

Both have entries in the component catalogue (Updates). Customer words come from `update.*`; the partner app's are
in English in code.

## Visit photos

A professional takes before photos at the door and after photos when the work is done; the customer and the support
team look at them. In `Photos.kt`:

- `PhotoStrip(photos, onOpen, onRemove, removeLabel, onRetry, retryLabel, addLabel, onAdd, addBusy)`: square
  thumbnails that wrap onto as many lines as they need. A `StripPhoto` is on the server (a `url`), being sent (its
  `bytes`, with the loading sheen and a spinner) or not sent (dimmed; a tap sends it again). With `onRemove` each photo
  not being sent gets a small round remove button in a larger corner target (a retake); with `addLabel` an add tile
  with the camera icon ends the row. Each thumbnail is read out by its `description` ("Before photo 1").
- `PhotoViewerSheet(photos, start, onDismiss)`: photos large in a bottom sheet (never a dialog), swiped sideways,
  each shown whole with its title and a line under it (`ViewerPhoto`: "Before photo 1 of 2", "Taken at 9:42 AM").

New icon: `AppIcons.Camera`. Both have entries in the component catalogue. The customer's words come from
`booking.photos.*`; the partner app and the portal word them in English in code.
