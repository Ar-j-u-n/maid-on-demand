#!/usr/bin/env bash
# Builds an iOS app and launches it on an iPhone simulator. Called by `./gradlew runIos` (customer app)
# and `./gradlew runPartnerIos` (passes "partner").
# Uses SIMULATOR_ID if set; otherwise a booted iPhone simulator; otherwise the first available iPhone.
set -euo pipefail
cd "$(dirname "$0")/.."

if [[ "${1:-}" == "partner" ]]; then
  PROJECT="partnerIosApp/iosApp.xcodeproj"; BUNDLE_ID="com.maidondemand.partner.MoDPartner"; DERIVED="build/ios-derived-data-partner"
else
  PROJECT="iosApp/iosApp.xcodeproj"; BUNDLE_ID="com.maidondemand.app.MaidOnDemand"; DERIVED="build/ios-derived-data"
fi

pick_simulator() {
  if [[ -n "${SIMULATOR_ID:-}" ]]; then echo "$SIMULATOR_ID"; return; fi
  local booted
  booted=$(xcrun simctl list devices booted | grep -E "iPhone" | head -1 | grep -oE "[0-9A-F-]{36}" || true)
  if [[ -n "$booted" ]]; then echo "$booted"; return; fi
  xcrun simctl list devices available | grep -E "^\s+iPhone" | head -1 | grep -oE "[0-9A-F-]{36}"
}

SIM=$(pick_simulator)
if [[ -z "$SIM" ]]; then echo "No iPhone simulator found. Install one in Xcode > Settings > Components." >&2; exit 1; fi
echo "Using simulator $SIM"

xcrun simctl boot "$SIM" 2>/dev/null || true
open -a Simulator --args -CurrentDeviceUDID "$SIM" || true

# Signed to run locally (ad hoc; no team needed): the Keychain, where the apps keep their sign-in token
# (IosSecretStore), needs the application-identifier entitlement that signing adds. An unsigned build has none.
xcodebuild -project "$PROJECT" -scheme iosApp -configuration Debug \
  -destination "id=$SIM" -derivedDataPath "$DERIVED" build | grep -E "error:|BUILD (SUCCEEDED|FAILED)" || true

APP=$(find "$DERIVED/Build/Products/Debug-iphonesimulator" -maxdepth 1 -name "*.app" | head -1)
if [[ -z "$APP" ]]; then echo "iOS build failed; run the xcodebuild command above without the filter to see why." >&2; exit 1; fi

xcrun simctl bootstatus "$SIM" -b >/dev/null
xcrun simctl install "$SIM" "$APP"
xcrun simctl launch "$SIM" "$BUNDLE_ID"
