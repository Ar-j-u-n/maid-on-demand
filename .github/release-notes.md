Android builds of both apps, made by the [Release workflow](https://github.com/Ar-j-u-n/maid-on-demand/actions/workflows/release.yml) from this tag after the unit tests passed.

| File | What it is |
|---|---|
| `MaidOnDemand-customer-*.apk` | The customer app. Works on its own: the backend is built in, so no server is needed. |
| `MoD-Partner-*.apk` | The professionals' app. Needs the maid-booking server running: see [The whole system](https://github.com/Ar-j-u-n/maid-on-demand#the-whole-system). |
| `SHA256SUMS.txt` | Checksums of both, to check a download (`shasum -a 256 -c SHA256SUMS.txt`). |

**Try the customer app on an Android phone (8.0 or newer)**

1. Download `MaidOnDemand-customer-*.apk` on the phone and open it. Allow installs from your browser or Files when Android asks.
2. Sign in with any Indian mobile number (10 digits starting with 6 to 9) and the code **123456**. No SMS is sent.
3. Add an address, add a service, pick a time and pay. Payments are simulated: use the demo UPI ID (**Use demo ID**) or the test card 4242 4242 4242 4242 (any future expiry, any 3-digit code). No money moves.

These are debug builds, signed with a key made for each release: to install a newer release, uninstall the older one first. The developer menu (**Account → Developer menu**) makes the backend slow or fail on purpose, to show how the app copes. iOS: build from source on a Mac (`./gradlew runIos`); see the [README](https://github.com/Ar-j-u-n/maid-on-demand#readme).
