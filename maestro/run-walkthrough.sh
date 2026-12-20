#!/usr/bin/env bash
# One booking from both sides, recorded: the customer app on an iPhone simulator books and pays, the partner app on an
# Android emulator accepts, arrives, photographs and starts the visit with the customer's code, then finishes it, and
# the customer sees the visit's photos. Every step leaves a screenshot (docs/walkthrough/) and every stage a video.
#
# Needs: Maestro (https://maestro.mobile.dev), a booted iPhone simulator with the customer app installed (server
# backend), an Android emulator with the partner app installed, and the server on localhost:8080 started with
#   --spring.profiles.active=dev --booking-changes.on-the-way-from-minutes=10080
# (so "On my way" works for tomorrow's visit at any time of day). Install fresh apps first: the flows start signed out.
# Build the partner app with -Pmaid.developerTools=false so its screens show what a partner sees, without the debug
# build's server switch, catalogue and photo library.
# The server allows one sign-in code a number every 30 s and 5 an hour, so leave a minute between runs.
#
# Usage: [CUSTOMER_APP=path/to/Maid on Demand.app] maestro/run-walkthrough.sh [ios-device-udid] [android-serial]
# Options (environment): CUSTOMER_APP reinstalls the customer app first; LAT and LNG put both devices somewhere else
# (default HAL Stage 2, Bengaluru); CUSTOMER_NAME names the new customer (default Kiran Rao) through ADMIN_MOBILE
# (default 9000000081, operations); FROM=<stage> with START_CODE and PARTNER_MOBILE resumes a run that stopped.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
IOS="${1:-booted}"
ANDROID="${2:-emulator-5554}"
MAESTRO="${MAESTRO:-$HOME/.maestro/bin/maestro}"
SHOTS="${SHOTS:-$ROOT/docs/walkthrough}"
VIDEOS="${VIDEOS:-$ROOT/../maid-walkthrough-videos}"
SEED="${SEED:-$ROOT/../maid-booking/src/main/java/com/example/maidbooking/infrastructure/seed/DemoMaids.java}"
# A new customer each run (no address yet): 98 and the clock's last eight digits.
CUSTOMER_MOBILE="${CUSTOMER_MOBILE:-98$(date +%s | tail -c 9)}"
WORK="$(mktemp -d)"
KEEP_WORK=0
FEEDER=""
cleanup() {
  if [[ -n "$FEEDER" ]]; then
    kill "$FEEDER" 2>/dev/null
    wait "$FEEDER" 2>/dev/null || true
  fi
  if [[ -n "$FEEDER" ]]; then # the emulator's own location again
    for p in "${PROVIDERS[@]}"; do
      adb -s "$ANDROID" shell cmd location providers remove-test-provider "$p" >/dev/null 2>&1 || true
    done
    adb -s "$ANDROID" shell appops set com.android.shell android:mock_location default >/dev/null 2>&1 || true
  fi
  [[ $KEEP_WORK -eq 0 ]] && rm -rf "$WORK"
  return 0
}
trap cleanup EXIT

if [[ "$IOS" == "booted" ]]; then
  IOS="$(xcrun simctl list devices booted | grep -Eo '[0-9A-F-]{36}' | head -1)"
fi
mkdir -p "$SHOTS/customer-ios" "$SHOTS/partner-android" "$VIDEOS"

# Both devices stand at the customer's address (LAT, LNG; default HAL Stage 2, Bengaluru). An emulator has no Wi-Fi or
# cell positioning, so a photo would wait in vain for a fix; Android's test location providers give it one every few
# seconds instead. Android marks those fixes as simulated, and the photo's stamp says so.
LAT="${LAT:-12.9719}"
LNG="${LNG:-77.6412}"
PROVIDERS=(fused gps network)
xcrun simctl location "$IOS" set "$LAT,$LNG"
adb -s "$ANDROID" shell appops set com.android.shell android:mock_location allow
for p in "${PROVIDERS[@]}"; do
  adb -s "$ANDROID" shell cmd location providers add-test-provider "$p" >/dev/null 2>&1 || true
  adb -s "$ANDROID" shell cmd location providers set-test-provider-enabled "$p" true
done
(
  while true; do
    for p in "${PROVIDERS[@]}"; do
      adb -s "$ANDROID" shell cmd location providers set-test-provider-location "$p" --location "$LAT,$LNG" --accuracy 5 \
        >/dev/null 2>&1
    done
    sleep 3
  done
) &
FEEDER=$!
# A camera app left open by an earlier run can hold a dead link to the partner app's photo folder (the partner app is
# restarted with its data cleared), and then can't save; start it fresh.
adb -s "$ANDROID" shell am force-stop com.android.camera2 >/dev/null 2>&1 || true

# The visible text on a device's screen, one line.
screen_text() {
  "$MAESTRO" --device "$1" hierarchy 2>/dev/null | python3 -c '
import sys, json
text = sys.stdin.read()
tree = json.loads(text[text.index("{"):])
out = []
def walk(node):
    for key in ("accessibilityText", "text"):
        value = node.get("attributes", {}).get(key)
        if value:
            out.append(value)
    for child in node.get("children", []):
        walk(child)
walk(tree)
print(" | ".join(out))'
}

# run <customer-ios|partner-android> <flow> [maestro -e args...]: one stage, recorded, its screenshots kept.
run() {
  local side="$1" flow="$2"; shift 2
  local device video="$VIDEOS/$side-${flow%.yaml}.mp4" out="$WORK/$side-$flow"
  echo "== $side: $flow"
  if [[ "$side" == customer-ios ]]; then
    device="$IOS"
    xcrun simctl io "$IOS" recordVideo --codec=h264 --force "$video" >/dev/null 2>&1 &
  else
    device="$ANDROID"
    adb -s "$ANDROID" shell screenrecord --time-limit 180 /sdcard/stage.mp4 >/dev/null 2>&1 &
  fi
  local recorder=$!
  sleep 1
  if ! kill -0 "$recorder" 2>/dev/null; then
    echo "The $side recorder didn't start. On a simulator, an earlier recording that was never stopped keeps it busy:" \
      "xcrun simctl shutdown $IOS && xcrun simctl boot $IOS, then run again." >&2
    exit 1
  fi
  local status=0
  "$MAESTRO" --device "$device" test --test-output-dir "$out" "$@" "$HERE/$side/$flow" || status=$?
  if [[ "$side" == customer-ios ]]; then
    kill -INT "$recorder" 2>/dev/null || true
    wait "$recorder" 2>/dev/null || true
  else
    adb -s "$ANDROID" shell pkill -INT screenrecord >/dev/null 2>&1 || true
    wait "$recorder" 2>/dev/null || true
    sleep 2
    adb -s "$ANDROID" pull /sdcard/stage.mp4 "$video" >/dev/null && adb -s "$ANDROID" shell rm /sdcard/stage.mp4
  fi
  find "$out" -path '*takeScreenshot*' -name '*.png' -exec cp {} "$SHOTS/$side/" \;
  if [[ $status -ne 0 ]]; then
    echo "Stage $side/$flow failed; Maestro's report is in $out" >&2
    KEEP_WORK=1
    exit $status
  fi
}

# Optional: give CUSTOMER_APP (the built .app) to reinstall the customer app before the run.
if [[ -n "${CUSTOMER_APP:-}" ]]; then
  xcrun simctl uninstall "$IOS" com.maidondemand.app.MaidOnDemand || true
  xcrun simctl install "$IOS" "$CUSTOMER_APP"
fi

# FROM=<stage> picks up a run that stopped part-way (the booking is still on the server), e.g. FROM=c04 with
# START_CODE and PARTNER_MOBILE from the failed run. Stages: c01 c02 c03 p01 p02 c04 p03 p04 c05 p05.
FROM="${FROM:-c01}"
STAGES=(c01 c02 c03 p01 p02 c04 p03 p04 c05 p05)
from_index=-1
for i in "${!STAGES[@]}"; do [[ "${STAGES[$i]}" == "$FROM" ]] && from_index=$i; done
if [[ $from_index -lt 0 ]]; then echo "FROM must be one of: ${STAGES[*]}" >&2; exit 2; fi
# stage <id> <side> <flow> [args]: runs the stage unless it comes before FROM.
stage() {
  local id="$1"; shift
  local i; for i in "${!STAGES[@]}"; do [[ "${STAGES[$i]}" == "$id" ]] && break; done
  [[ $i -ge $from_index ]] && run "$@"
  return 0
}

stage c01 customer-ios 01-sign-in.yaml -e CUSTOMER_MOBILE="$CUSTOMER_MOBILE"

# The customer app has no screen yet for the customer's own name, so the professional would see "Customer". An admin
# can set it, as support would on request; done before the booking, which keeps the name it was made with.
CUSTOMER_NAME="${CUSTOMER_NAME:-Kiran Rao}"
ADMIN_MOBILE="${ADMIN_MOBILE:-9000000081}"
SERVER="${SERVER:-http://localhost:8080}"
json() { python3 -I -c "import json, sys; print(json.load(sys.stdin)$1)"; }
name_customer() {
  local challenge token account
  challenge="$(curl -sf -X POST "$SERVER/api/v1/auth/code" -H 'Content-Type: application/json' \
    -d "{\"role\": \"ADMIN\", \"mobile\": \"$ADMIN_MOBILE\"}" | json '["challengeId"]')"
  token="$(curl -sf -X POST "$SERVER/api/v1/auth/verify" -H 'Content-Type: application/json' \
    -d "{\"challengeId\": \"$challenge\", \"code\": \"123456\"}" | json '["token"]')"
  account="$(curl -sf "$SERVER/api/v1/admin/customers?q=$CUSTOMER_MOBILE" -H "Authorization: Bearer $token" \
    | json '[0]["accountId"]')"
  curl -sf -X PATCH "$SERVER/api/v1/admin/customers/$account" -H "Authorization: Bearer $token" \
    -H 'Content-Type: application/json' -d "{\"name\": \"$CUSTOMER_NAME\"}" >/dev/null
  echo "Named the customer $CUSTOMER_NAME"
}
[[ $from_index -eq 0 ]] && name_customer
stage c02 customer-ios 02-add-address.yaml
stage c03 customer-ios 03-book-and-pay.yaml

if [[ $from_index -le 2 ]]; then
  # Who the booking went to, and the start code, as the customer's screen shows them.
  BOOKED="$(screen_text "$IOS")"
  NAME="$(sed -nE 's/.*: ([A-Z][a-z]+ [A-Z][a-z]+) will come to you.*/\1/p' <<<"$BOOKED")"
  START_CODE="$(sed -nE 's/.*when they arrive: ([0-9]) ([0-9]) ([0-9]) ([0-9]).*/\1\2\3\4/p' <<<"$BOOKED")"
  PARTNER_MOBILE="$(grep -Eo "\"9[0-9]{9}\", \"$NAME\"" "$SEED" | grep -Eo '9[0-9]{9}' | head -1)"
  if [[ -z "$NAME" || -z "$START_CODE" || -z "$PARTNER_MOBILE" ]]; then
    echo "Couldn't read the professional or the start code from the customer's screen: $BOOKED" >&2
    exit 1
  fi
  echo "Booked with $NAME ($PARTNER_MOBILE). To resume after a later failure: FROM=<stage> START_CODE=$START_CODE PARTNER_MOBILE=$PARTNER_MOBILE"
elif [[ -z "${START_CODE:-}" || -z "${PARTNER_MOBILE:-}" ]]; then
  echo "FROM=$FROM needs START_CODE and PARTNER_MOBILE (the failed run printed them)" >&2
  exit 2
fi

stage p01 partner-android 01-sign-in.yaml -e PARTNER_MOBILE="$PARTNER_MOBILE"
stage p02 partner-android 02-accept-and-go.yaml -e CUSTOMER_FIRST_NAME="${CUSTOMER_NAME%% *}"
stage c04 customer-ios 04-follow-the-visit.yaml
stage p03 partner-android 03-arrive-and-start.yaml -e START_CODE="$START_CODE"
stage p04 partner-android 04-finish.yaml
stage c05 customer-ios 05-after-the-visit.yaml -e RESUMED="$([[ "$FROM" == c05 ]] && echo 1 || echo 0)"
stage p05 partner-android 05-the-rest.yaml

echo "Screenshots: $SHOTS"
echo "Videos: $VIDEOS"
