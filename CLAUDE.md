# Maid on Demand: agent instructions

Two Kotlin Multiplatform + Compose Multiplatform apps (Android + iOS), the customer app and the partner
app, and a web admin portal (Kotlin/Wasm), all sharing `core` and `designsystem`. Read docs/ARCHITECTURE.md first (map, security, error contract, known debt), README.md for what they do, DESIGN.md for why they are built
this way, docs/PRD.md for product scope and docs/DESIGN_SYSTEM.md for the UI rules.

## Commands

- `./gradlew unitTests`: all JVM unit tests (core + builtin + shared + partner + admin). Run before saying anything works.
- CI (`.github/workflows/ci.yml`) runs `unitTests koverLog`, then `:androidApp:assembleDebug
  :partnerAndroidApp:assembleDebug :admin:wasmJsBrowserDistribution`. A new test module or app goes into it too.
- Release (`.github/workflows/release.yml`) runs on a `v<versionName>` tag: unit tests, then both debug APKs as a
  GitHub Release. Raise `versionName` in both Android apps before tagging a new version.
- `./gradlew koverHtmlReport`: the same with coverage, report at `build/reports/kover/html/index.html`.
- App icons: edit `scripts/app_icons.py`, then `python3 scripts/app_icons.py --write`; never edit the generated files.
- `./gradlew :core:iosSimulatorArm64Test :shared:iosSimulatorArm64Test :partner:iosSimulatorArm64Test`: the
  same tests on Kotlin/Native. Run after changing tests: some names that compile on the JVM don't compile on Native.
- `./gradlew runAndroid` / `runIos` (customer), `runPartnerAndroid` / `runPartnerIos` (partner): build and launch.
- `./gradlew :shared:compileKotlinJvm :partner:compileKotlinJvm :admin:compileKotlinJvm`: the fastest compile
  check for UI code. A design-system change also needs `:admin:compileKotlinWasmJs` (the web target).
- `./gradlew runAdmin`: builds the portal (`:admin:wasmJsBrowserDistribution`) and serves it from
  `../maid-booking` at http://localhost:8080/admin/ (admin `9000000099`, code 123456).
- iOS builds from the command line need `-sdk iphonesimulator ARCHS=arm64 ONLY_ACTIVE_ARCH=YES`
  (`scripts/run-ios.sh` does this); a generic simulator destination asks Gradle for x86_64 and fails.
- Against the real server: start `../maid-booking` with `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`
  (without `dev` it refuses to start: no token secret), then
  `MAID_BOOKING_URL=http://localhost:8080 ./gradlew :core:jvmTest --tests '*LiveServerSmokeTest*'`.
- `scripts/contract-test.sh`: builds and starts the server on port 18081, runs the backend contract against it
  (`ServerContractTest`) and stops it; the exit code is the tests'. See README, *Contract tests*.

## Layout

- `core/`: no Compose. Models (`model/`), `MaidApi` and `ApiError` (`api/`), the Ktor client for the
  maid-booking server and its DTO mapping (`http/`), repositories (`data/`), the shop (`store/`),
  `CheckoutEngine` (`checkout/`), instant form checks (`input/`), settings and secrets (`storage/`: `KeyValueStore`,
  `SecretStore`), the developer menu's network simulation
  (`simulation/`, debug builds only), `AppClock` (`time/`), the device headers and attestation seam (`device/`).
- `builtin/`: the built-in backend that ships in the customer app (default for a fresh debug build; `-Pmaid.backend=server`
  changes it). `BuiltInServer`, `BuiltInMaidApi`, the shop, seed data and copies of the server's rules; the server's words,
  catalogue, help and photos are a snapshot synced from `../maid-booking` at build time (`ContentSnapshotTest` guards it).
  `BuiltInServer` is a front desk: it takes the lock and hands each call to a desk (`SignInCodes`, `CatalogueDesk`,
  `BookingDesk`, `PaymentDesk`, `RefundDesk`, `MoneyDesk`, `PlacesDesk`) over one `ServerRecords`; `Shop` likewise
  over `ShopWindow`, `CartDesk` (rules in `CartRules`) and `Promotions`.
- `testing/`: test-only. The built-in backend's parts under their old names (`FakeServer`, `FakeMaidApi`, ...).
  Only `commonTest` source sets depend on it; nothing in an app may (the APKs are checked for its classes).
  `core/partner`: the partner API (`PartnerApi`, `HttpPartnerApi`) and its models. `core/admin`: the admin
  API (`AdminApi`, `HttpAdminApi`) and its models. `core/ui/Load` and
  `core/format` (rupees, ratings) are shared by both apps.
- `designsystem/`: tokens (`theme/`), flat surfaces and drawn art (`components/`), glass for sign-in (`glass/`), the
  login motion and video (`motion/`), and the in-app `ComponentCatalogue`.
- `shared/`: customer app UI. `AppGraph` (manual DI), routes in `navigation/Routes.kt`, one package per
  feature under `feature/`, each with a screen and a ViewModel.
- `partner/`: partner app UI. `PartnerGraph` (manual DI, session), `PartnerViewModels.kt`, `PartnerApp.kt`
  (routes and tabs), screens under `screens/`. Server only: no fake backend.
- `admin/`: the admin portal. `Navigation.kt` (hash routes, `Navigator`, `AdminSession`), `PageModels.kt` (one
  plain state holder per page, scoped to the page's composition), pages in `PartnerPages.kt` and
  `CustomerAndBookingPages.kt`, copy helpers in `Labels.kt`, the Devices card on both detail pages in `DevicesCard.kt`
  (state in `DevicesModel.kt`). `wasmJsMain/Main.kt` is the browser entry point.
- `androidApp/`, `iosApp/`, `partnerAndroidApp/`, `partnerIosApp/`: entry points only. Keep them tiny.

## Rules that must not break

1. **Time:** never call `Clock.System` or use the device zone outside `SystemIstClock`. Take an `AppClock`.
   Display times with `IstFormat` and append "IST". (The one exception: the platform's device context reads the
   phone's zone id to report it in `X-Client-TimeZone`; nothing shows or computes with it.)
2. **Money safety (CheckoutEngine):**
   - one booking key per checkout;
   - the payment key changes only after a definite decline, or a method change while nothing is in doubt;
   - every retry reuses the current key;
   - never call pay when the outcome is unknown: poll status instead;
   - `pay()` must stay ignored while a step runs (double tap).
3. **Idempotency:** every write through `MaidApi` takes a key from the caller. Keys that must survive
   process death live in `SavedStateHandle`.
4. **The server decides.** Prices, refunds, slots, the wallet and whether a booking can be cancelled are the
   server's (e.g. show *Cancel* only when `booking.cancel.allowed`). `core/input` checks a form before sending,
   for instant feedback only; the server's 400 `errors` are still the answer. Don't copy a rule into a screen.
5. **Saved state:** routes carry only strings and longs. ViewModel state that must survive process death
   goes in `SavedStateHandle` as primitives or JSON strings.
6. **Platform code:** no `expect`/`actual` unless an interface passed in from the platform can't do the job.
   The exceptions are `defaultHttpEngine()` and the platform views in `designsystem/motion`
   (`LoopingVideo`, `rememberVideoAvailable`, `LightStatusBarIcons`). Each has a `wasmJs` actual too.
7. **One contract:** a `MaidApi` change goes into `HttpMaidApi`, the built-in backend in `:builtin` and the routing in
   `shared/.../backend/Routed.kt`; the built-in backend must
   raise the same `ApiError` the server's answer maps to. Map server answers by status, the problem's `code` and
   field names (`ServerErrors`), never by message text. Payments use simulated instruments only (`DEMO_UPI_ID`,
   `DEMO_CARD_TOKEN`, the decline card's `tok_decline`), carried as a `PaymentInstrument` that can't hold anything
   else (`core/payment/DemoPayments.kt`). The card page accepts the published test cards only and never keeps or
   sends a card number; the UPI page has no PIN field.
   - **Money is paise.** What was charged, paid, refunded or earned is a `Long` named `…Paise`, kept exactly and
     shown with `money()`. Whole-rupee `Int` is only for rate cards and quotes.
   - **Developer tools are debug-only.** The developer menu, the network simulation, the server switch and the
     component catalogue exist only when the graph's `developerTools` is true (a debuggable build). The partner
     Android debug build can leave them out with `-Pmaid.developerTools=false`, for recording the walkthrough.

8. **UI only from the design system.** Screens in `shared`, `partner` and `admin` compose `designsystem` components
   and tokens. No `androidx.compose.material3` components, raw `Text` styling, colours or one-off cards
   in screens. A missing piece goes into `designsystem` with a `ComponentCatalogue` entry, for every client.
9. **Bottom sheets, never dialogs.** `ConfirmSheet`, `ActionSheet`, `FormSheet` or `AppBottomSheet`. No `AlertDialog`.
   Two buttons together are always a `ButtonPair`: side by side, outlined secondary on the left, filled primary on
   the right (red when `destructive`). Never two stacked buttons.
10. **Partner contract:** a `PartnerApi` change goes into `HttpPartnerApi`, `PartnerErrors` (map by the
   problem `code`) and the test fake in `PartnerViewModelsTest`. Payout is the price less 20%; the start
   code is accepted from 15 minutes before the visit, or any time before it ends once they've tapped "I've arrived". Any number signs up; only an `APPROVED` professional has a
   `maidId` in `PartnerSessionRepository` and sees the jobs tabs, everyone else sees the joining screen.
   Withdrawals are simulated and carry an Idempotency-Key kept from the moment the sheet opens.
   **Visit photos:** the server refuses the start code without the before photos and finishing without the after
   photos (`visit-photos.min-before` / `min-after`); the app only mirrors that (`nextStep`, `photosHint` in
   `VisitJourney.kt`). Photos come from the camera seam (`partner/camera/VisitCamera`, built by the activity or view
   controller like `PositionSource`), never the library in a release build. The phone's name stamped on a photo is the
   device details every request already carries (rule 13), not a value of the photo's own. Photo links are short-lived signed paths: resolve them against
   the server address (`VisitPhotos.resolved`, or `image()` on customer screens), never store them.
11. **Admin contract:** an `AdminApi` change goes into `HttpAdminApi` and `FakeAdminApi` (admin tests). Every
   admin change on the server is audited; reject, suspend, delete, cancel and reassign need a reason. The
   portal never shows a booking's start code: only the customer should know it. Visit photos with their stamp
   facts (`PhotoStamp`) are for the portal only; customers and professionals get them without.
12. **App updates:** `ReleaseApi` (`core/release`) is answered by `HttpMaidApi`, `HttpPartnerApi` and the built-in
   backend's `BuiltInReleaseApi`, which mirrors the server's `app-versions.*` defaults. `UpdateChecker` decides what
   to show: a failed check never blocks start-up, and Later is remembered per release. A HARD prompt
   (`UpdateRequiredPage`) can't be dismissed, except a developer menu pretend one. Opening the store goes only
   through `AppUpdater` (`AndroidAppUpdater`, `IosAppUpdater`). Google Play in-app updates belong in a future
   `PlayInAppUpdater` behind it, not in screens. Version numbers come from the platform, never a constant.

13. **Device details:** every HTTP client of the server installs `identifyDevice(device[, attestation])`
   (`core/device/DeviceHeaders.kt`), taking `device: DeviceContext?` and, if it makes sensitive calls, `attestation`;
   the graphs pass the platform's. A sensitive call is marked `sensitive(SensitiveAction.X)`, and the server's
   handler `@Integrity(IntegrityAction.X)` with the same name. Never send a hardware id (IMEI, serial, MAC, Android
   ID, advertising id); a new header needs `docs/DEVICE_DATA.md`, the store listings and the server's `ClientInfo`
   changed together. The portal never shows a session's token or full id (a device's `id` is a short handle).
14. **Security** (README, *Security*): secrets (sign-in tokens) go in `SecretStore` (Android Keystore, iOS Keychain),
   never in `KeyValueStore`; a key that an older version kept in the settings is listed in the graph's
   `secrets.prepare(movedKeys = ...)` so the update moves it. Nothing logs a token or personal data. Plain HTTP is
   allowed only in debug builds and only to the developer's computer (Android `src/debug/res/xml`, iOS
   `LOCAL_SERVER` in `Config.xcconfig`). Release builds run R8: code found by reflection needs a keep rule in
   `core/consumer-rules.pro`, checked with `./gradlew :androidApp:assembleRelease :partnerAndroidApp:assembleRelease
   -Pmaidondemand.serverUrl=https://api.example.com`. Certificate pinning is deliberately not set up yet.

## Tests

- Tests live in `commonTest`. Use `runTest` and virtual time; build the clock from the test scheduler
  (`TestClock` in each module's test support file) and use `Latency.NONE`.
- Backtick test names: no commas, colons, semicolons or dots (Kotlin/Native rejects them).
- ViewModel tests extend `ViewModelTest` (sets `Dispatchers.Main`). Simulate process death with
  `SavedStateHandle.afterProcessDeath()`.
- A new failure mode needs a `FakeServer` or `CheckoutEngine` test that shows a retry can't double-charge
  or double-book.
- Partner tests: `HttpPartnerApiTest` (core, MockEngine) and `PartnerViewModelsTest` (partner, a fake
  `PartnerApi` and a fixed clock).
- Admin tests: `AdminModelsTest` (state holders against `FakeAdminApi`), `DevicesModelTest` and `NavigationTest`
  (routes, session).
- Device headers: `DeviceHeadersTest` (core) checks every client of the server sends them and sensitive calls carry
  the attestation token; add a new client to it.
- The portal has no UI tests; check it in a browser against the server (`./gradlew runAdmin`).
- Journey UI tests (`shared/src/jvmTest/.../journey`, `partner/src/jvmTest/.../journey`): the real screens on the
  desktop JVM with `runComposeUiTest`, in `unitTests`; only them: `./gradlew :shared:jvmTest :partner:jvmTest --tests
  '*JourneyTest*'`. JVM only (Compose's desktop test runner), so they live in `jvmTest`, not `commonTest`.
  - Drive screens through the per-screen robots (`CustomerRobots.kt`, `PartnerRobots.kt`); a test reads as the journey.
  - Find nodes by visible text or content description, from the copy keys (`app.words[...]`), not English. The
    partner app has no copy keys yet, so its robots use its strings.
  - `Modifier.testTag` only where text isn't a stable handle, named in the app's one `TestTags` object
    (`shared/.../ui/TestTags.kt`).
  - No sleeps: wait with `awaitNode`/`awaitThat` (`Journey.kt`), which step Compose's test clock; the app clock and
    `Dispatchers.Main` run on the same scheduler (`runJourney`).
  - Seed what a screen can't do on the JVM (an address needs maps) through the backend's API, never by hand.
  - The partner app has no built-in backend; `BuiltInPartnerDesk` (test only) plays the server's partner side
    over the built-in customer backend. Keep its rules in step with the server's (the before photo the start code
    needs included). The harness launches the app with `TestCamera`, which takes a tiny JPEG at once.
  - Endless animations must use `withInfiniteAnimationFrameNanos` (or `rememberInfiniteTransition`), which the tests
    switch off; a raw `withFrameNanos` loop never lets a screen go idle.
- Contract tests (`builtin/src/jvmTest/.../contract`): one `BackendContract` of scenarios, run against the built-in
  backend in `unitTests` and against a real server by `scripts/contract-test.sh`. A behaviour both backends have
  belongs there; when they disagree, fix the side that is wrong. They run on real time (a server has its own clock),
  each scenario signs in afresh and books its own visit, and payments use the demo cards only.
- HTTP tests use Ktor's `MockEngine` with canned server JSON (`HttpMaidApiTest`), inside `httpTest { }`:
  it runs on real time, because the mock engine answers on another thread and virtual time would fire
  the client timeout. Error bodies are `application/problem+json`.

## Conventions

- UI copy: plain, sentence case, says what happened and what to do next. Errors don't apologise.
  Payments always say "(simulated)".
- Version control: the project owner asked for no Git operations. Don't commit, branch or init.
- READMEs: every project's README (`README.md`, `shared/`, `partner/`, `admin/`, `../maid-booking/`) follows
  `docs/README_TEMPLATE.md`, same sections in the same order. A UI change that alters a recorded step means running
  `maestro/run-walkthrough.sh` again (and `scripts/admin-walkthrough.cjs` for the portal) so the screenshots match.
