# Device data: what the apps send about the phone, and why

A short privacy note for the device details the customer app, the partner app and the admin portal send with every
request (the server README, *Devices and device integrity*, has the technical side).

## What is collected

| Data | Example | Collected by |
|---|---|---|
| App, version and build | partner 1.2 (7) | both apps, the portal (app only) |
| Platform and OS version | Android 15, iOS 18.2 | both apps, the portal (platform only) |
| Phone maker and model | samsung SM-S911B, Apple iPhone15,3 | both apps |
| Language and region | en-IN | both apps, the portal |
| Time zone | Asia/Kolkata | both apps, the portal |
| Install id | a random UUID made on first launch | both apps, the portal (one per browser) |
| Attestation token (later) | a short-lived Play Integrity or App Attest token | both apps, on sensitive actions only |

**Not collected:** IMEI, serial number, MAC address, Android ID, identifierForVendor, advertising ids, the SIM,
installed apps or anything else that identifies the hardware or follows a person across apps.
The install id is made by our app and is gone when the app is uninstalled or its data cleared.

## Why

- **Support and fixing problems:** "it doesn't work on my phone" can be matched to the app build, OS and model, and
  a request's log lines to the install that sent it.
- **Account security:** the admin portal lists the phones signed in to an account so the team can sign a lost or
  unknown one out.
- **Fraud prevention:** one install signing in to many accounts, or (once attestation is on) a modified app or an
  emulator at a sign-in, a visit or a payment, can be spotted and, by configuration, refused.

It is not used for advertising or shared with anyone.

## How long it is kept

- **With the session:** the latest details are stored on each signed-in session and deleted with it: on sign-out,
  when an admin signs the device out, on suspension or account deletion (all revoke the session), and at the latest
  when the session expires (30 days), by the hourly session sweep.
- **In the server's logs:** each request's log lines carry the app, version, platform, model and install id. They are
  kept as long as the logs are; production should rotate logs after 30 days.
- **Device checks:** with an integrity action in `record` or `block`, the verdict (not the token) is in the audit log
  with the install id. The audit log follows the account's retention.

## What the store listings must say

- **Google Play, Data safety:** "Device or other IDs" (the install id) and "App info and performance: Diagnostics"
  (app version, OS, model), collected, not shared, processed for *App functionality*, *Fraud prevention, security and
  compliance* and *Analytics* (support diagnostics); encrypted in transit; deletion on request through account
  deletion.
- **Apple App Store, privacy labels:** "Identifiers: Device ID" (the install id) and "Diagnostics: Other Diagnostic
  Data", linked to the user (they are stored with the signed-in session), not used for tracking, purposes *App
  Functionality* and *Analytics*. App Attest itself needs no label.

Update this note, both listings and the server README together whenever a header is added or its use changes.
