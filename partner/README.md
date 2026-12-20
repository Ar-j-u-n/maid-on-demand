# MoD Partner (the professionals' app)

The app a cleaner, cook or dishwasher uses to work through Maid on Demand. They apply to join, set their days, hours,
services and prices, accept or decline requests, go to the home, prove they are there, take before and after photos,
start each visit with the customer's 4-digit code, finish it, and withdraw what they earned.

| | |
|---|---|
| Platforms | Android 8.0+ (API 26), iOS 15.3+ |
| Talks to | the maid-booking server (always: a professional's jobs only make sense on the shared server) |
| Code | `partner/` (screens, view models, navigation), `partnerAndroidApp/`, `partnerIosApp/`; shares `core/` and `designsystem/` with the customer app |

## Run it in 5 minutes

You need JDK 17, the Android SDK or Xcode 26+, and the server running.

```bash
cd ../maid-booking && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev   # terminal 1: the server, code 123456
cd ../maid-on-demand && ./gradlew runPartnerAndroid                          # terminal 2: emulator or phone
# or: ./gradlew runPartnerIos                                                 # iPhone simulator
```

Sign in with a professional's number and the code **123456**: `9000000001` is Asha Nair (Indiranagar), up to
`9000000009`; `9000000201` to `9000000221` work in seven other cities. A number the server doesn't know starts the
joining application. The app finds the server at `10.0.2.2:8080` on the emulator and `localhost:8080` on the
simulator; **Server** on the sign-in screen changes it.

To see a job arrive, book with the customer app (see [the customer app's README](../shared/README.md)).

## App flow

Recorded on an Android emulator by `maestro/run-walkthrough.sh`, against the same booking the customer made on the
iPhone simulator. The screenshots are in [docs/walkthrough/partner-android](../docs/walkthrough/partner-android).

**1. Sign in and see the request.** The request shows the payout (the price less the commission), the tasks, when and
where.

| Sign in | Code sent | New request | Request details |
|---|---|---|---|
| ![](../docs/walkthrough/partner-android/01-sign-in.png) | ![](../docs/walkthrough/partner-android/02-code-sent.png) | ![](../docs/walkthrough/partner-android/03-new-request.png) | ![](../docs/walkthrough/partner-android/04-request-details.png) |

**2. Accept and go.** Accepting confirms the customer's booking at once. "I'm on my way" shares the phone's location
with the customer until arrival.

| Accepted | On the way |
|---|---|
| ![](../docs/walkthrough/partner-android/05-accepted.png) | ![](../docs/walkthrough/partner-android/06-on-the-way.png) |

**3. Arrive, photograph, start.** "I've arrived" sends a location fix. The visit can't start until at least one
before photo of the home as it was found is sent. Then the customer's start code: a wrong code is refused.

| Before photos needed | Camera | Before photo sent | Wrong code refused | Visit started |
|---|---|---|---|---|
| ![](../docs/walkthrough/partner-android/07-before-photos-needed.png) | ![](../docs/walkthrough/partner-android/08-camera.png) | ![](../docs/walkthrough/partner-android/09-before-photo-taken.png) | ![](../docs/walkthrough/partner-android/10-wrong-code-refused.png) | ![](../docs/walkthrough/partner-android/11-visit-started.png) |

**4. Finish.** "Finish visit" waits for at least one after photo, then asks once more.

| After photo sent | Finish the visit | Visit complete |
|---|---|---|
| ![](../docs/walkthrough/partner-android/12-after-photo-taken.png) | ![](../docs/walkthrough/partner-android/13-finish-the-visit.png) | ![](../docs/walkthrough/partner-android/14-visit-complete.png) |

**5. The rest of the app.**

| Earnings | Availability | Account |
|---|---|---|
| ![](../docs/walkthrough/partner-android/15-earnings.png) | ![](../docs/walkthrough/partner-android/16-availability.png) | ![](../docs/walkthrough/partner-android/17-account.png) |

Also in the app, not in the recording: the joining application and its review status, the papers (ID and address
proof) and UPI payout details, asking the customer for more time, giving a job up, a visit that couldn't be served,
and deleting the account.

## Video

The flow above in 54 s: sign in, accept and set off, arrive, before photo, a wrong then the right start code,
after photo, finish, then earnings, availability and the account. Trimmed from the ten stage recordings of `maestro/run-walkthrough.sh`: waits and still screens are cut short, every
action is kept at its real speed, and a band above the phone names each step.

<!-- partner-walkthrough.mp4 -->
https://github.com/user-attachments/assets/3d96ce7a-5946-4ae1-a072-583ea5a9a910

## Architecture

```mermaid
flowchart LR
  subgraph Phone["Partner app (one Kotlin codebase)"]
    UI["Screens<br/>(Compose Multiplatform)"] --> VM["View models<br/>(StateFlow)"]
    VM --> Repo["PartnerSessionRepository<br/>HttpPartnerApi (core)"]
    VM --> Cam["VisitCamera<br/>Android: the camera app (TakePicture)<br/>iOS: UIImagePickerController"]
    VM --> Loc["Location<br/>(LocationManager / CoreLocation)"]
    Repo --> Live["ServerLiveChanges<br/>GET /events"]
  end
  Repo -->|"HTTPS, Bearer token,<br/>X-Client-* headers"| S[("maid-booking server")]
  Live --> S
```

- **One codebase, two platforms.** `partner/` holds every screen and view model in common Kotlin. The Android and
  iOS folders only start the app and supply the camera, location and the secure token store (Android Keystore, iOS
  Keychain).
- **`PartnerGraph`** builds everything by hand (no DI framework): the HTTP client, the repositories and the view
  models. Tests build it with fakes.
- **Live jobs.** While on screen the app holds `GET /events` open, so a new or handed-on job appears without a
  refresh. Pushes carry ids only.
- **The visit is a state machine on the server** (accepted, on the way, arrived, started, done). The app shows what
  the server says is allowed next, so a button can't offer something the server would refuse.

## Tech stack

| Layer | Choice | Why |
|---|---|---|
| Language | Kotlin 2.5 (Multiplatform) | One codebase for Android and iOS, with native performance |
| UI | Compose Multiplatform 1.13, Material 3 | The same UI code on both platforms and the shared design system |
| State | AndroidX lifecycle view models, `StateFlow` | Survives rotation; testable without a device |
| Navigation | AndroidX Navigation (Compose) 2.10 | Type-safe routes, predictive back |
| Network | Ktor 3.6 (OkHttp on Android, Darwin on iOS), kotlinx.serialization | One HTTP client for both platforms |
| Images | Coil 3 | Photo thumbnails and the server's pictures |
| Secrets | Android Keystore, iOS Keychain (`SecretStore`) | The sign-in token never sits in plain preferences |
| Release | R8 shrinking and obfuscation; HTTPS only outside debug | See the main README, *Security* |

## Decisions and trade-offs

- **The partner app has no built-in backend.** The customer app can run alone; this one can't, because a job only
  exists on the shared server. Its tests use a fake server instead.
- **Photos are required, not optional.** Before photos gate the start code and after photos gate "Finish visit",
  as the product owner asked: a visit isn't complete without them. The cost: an older app version that can't take
  photos can't start visits once the server requires them, so the server's minimum (`visit-photos.min-before`,
  `min-after`) and the app's forced update have to be rolled out together.
- **Camera only in release builds.** Debug builds can pick from the library (a simulator has no camera); release
  builds can't, so an old photo can't stand in for today's visit. `-Pmaid.developerTools=false` leaves the library
  and the other developer tools out of an Android debug build too, as for the walkthrough recordings.
- **The server stamps the photo**, not the phone: time, where the phone said it was, which phone and the booking are
  burned into the picture on the server, so the app can't fake its own watermark.
- **Words are in the code, in English.** Only the customer app's words come from the server; for professionals, a
  release is acceptable for a word change today.

## Tests

81 tests on the JVM: view models against a fake server, and journey UI tests that drive the real screens (sign in,
accept, go, arrive, photos, wrong code, right code, finish) without a device.

```bash
./gradlew :partner:jvmTest                         # all of them
./gradlew :partner:jvmTest --tests '*JourneyTest*' # only the journeys
```

The flow above is also an end-to-end test on a real emulator: `maestro/run-walkthrough.sh` fails at the first step
that doesn't behave.

## Known limits

- Payouts to UPI are simulated: no money moves.
- Fake-location and far-arrival checks are off in the dev profile so the walkthrough can run on an emulator; in
  production "I've arrived" is refused from a simulated location or far from the address.
- A photo waits up to 5 seconds for the phone's position; without a fix it is still sent, and its stamp says
  "Location not shared". The recorded walkthrough feeds the emulator through Android's test location providers, so
  its stamps say "simulated location", as they would for a phone with a fake-location app.
- A photo can be lost if Android closes the app while the camera is open (low memory); the professional taps
  **Take photo** again and nothing half-done reaches the server.
- Visit photo links last minutes; a visit page left open for long shows grey frames until pulled down.
- The iOS release build needs the production server address set (`SERVER_URL` in `partnerIosApp/Config.xcconfig`).
- English only.

## How it was built

After the customer app, on the same `core` and design system: sign-in and jobs first, then the visit and the start
code, availability and earnings, joining and papers, then visit tracking, before and after photos and the location
checks. Every screen is made of design-system components with a catalogue entry, every change ran the whole test
suite, and each stage was checked on an emulator and a phone. How AI tools were used is in
[AI_USAGE.md](../AI_USAGE.md).

## Reference

- [The main README](../README.md): every project, the developer menu, security, known issues.
- [The partner app, in detail](../README.md#the-partner-app): joining, photos, location, earnings, deleting an account.
- [The server's partner endpoints](https://github.com/Ar-j-u-n/maid-booking/blob/main/README.md#serving-the-partner-app).
- [docs/DESIGN_SYSTEM.md](../docs/DESIGN_SYSTEM.md): the components.
- [docs/DEVICE_DATA.md](../docs/DEVICE_DATA.md): what the app says about the phone, and why.
