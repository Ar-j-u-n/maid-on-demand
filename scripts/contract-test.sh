#!/usr/bin/env bash
# Runs the backend contract (builtin/src/jvmTest/.../contract) against a real maid-booking server:
#   1. builds the server's jar from ../maid-booking when it is missing or older than the server's code;
#   2. starts it on port 18081 with the dev profile (in memory: every run starts from the demo data), with sign-in
#      codes allowed back to back and "On my way" allowed a week ahead, so every scenario can run at any time of day;
#   3. waits until it answers, runs only ServerContractTest against it, and always stops the server it started.
# The exit code is the tests'. A run where a scenario was skipped counts as a failure: nothing here should skip.
# MAID_BOOKING_DIR: another server folder. CONTRACT_PORT: another port. Needs java, curl and the Gradle wrapper.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT=$(pwd)
SERVER="${MAID_BOOKING_DIR:-$ROOT/../maid-booking}"
PORT="${CONTRACT_PORT:-18081}"
BASE="http://localhost:$PORT"
RESULTS="$ROOT/builtin/build/test-results/jvmTest/TEST-com.maidondemand.builtin.contract.ServerContractTest.xml"

if [[ ! -f "$SERVER/pom.xml" ]]; then
  echo "No maid-booking server at $SERVER. Set MAID_BOOKING_DIR to its folder." >&2; exit 1
fi
if (echo > "/dev/tcp/127.0.0.1/$PORT") 2>/dev/null; then
  echo "Something already listens on port $PORT. Stop it or set CONTRACT_PORT; this script tests only a server it started." >&2
  exit 1
fi

JAR=$(find "$SERVER/target" -maxdepth 1 -name "maid-booking-*.jar" 2>/dev/null | head -1 || true)
if [[ -z "$JAR" || -n "$(find "$SERVER/src/main" "$SERVER/pom.xml" -newer "$JAR" -print -quit)" ]]; then
  echo "Building the server jar in $SERVER ..."
  (cd "$SERVER" && ./mvnw -q -DskipTests package)
  JAR=$(find "$SERVER/target" -maxdepth 1 -name "maid-booking-*.jar" | head -1)
fi

LOG=$(mktemp -t maid-contract-server)
java -jar "$JAR" --spring.profiles.active=dev --server.port="$PORT" \
  --auth.resend-after-seconds=0 --auth.max-codes-per-hour=1000 \
  --booking-changes.on-the-way-from-minutes=10080 > "$LOG" 2>&1 &
SERVER_PID=$!

stop_server() {
  if kill -0 "$SERVER_PID" 2>/dev/null; then
    kill "$SERVER_PID" 2>/dev/null || true
    wait "$SERVER_PID" 2>/dev/null || true
  fi
  rm -f "$LOG"
}
trap stop_server EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

echo "Starting the server on $BASE (pid $SERVER_PID) ..."
for _ in $(seq 1 120); do
  if ! kill -0 "$SERVER_PID" 2>/dev/null; then
    echo "The server stopped while starting:" >&2; tail -40 "$LOG" >&2; exit 1
  fi
  if curl -sf -o /dev/null "$BASE/api/v1/cities"; then break; fi
  sleep 0.5
done
if ! curl -sf -o /dev/null "$BASE/api/v1/cities"; then
  echo "The server didn't answer within a minute:" >&2; tail -40 "$LOG" >&2; exit 1
fi

set +e
MAID_CONTRACT_SERVER="$BASE" ./gradlew :builtin:jvmTest --tests 'com.maidondemand.builtin.contract.ServerContractTest' --rerun
RESULT=$?
set -e

if [[ $RESULT -eq 0 ]] && ! grep -q 'tests="[1-9][0-9]*" skipped="0" failures="0" errors="0"' "$RESULTS" 2>/dev/null; then
  echo "The contract didn't run in full against the server (skipped or missing scenarios): see $RESULTS" >&2
  RESULT=1
fi
if [[ $RESULT -eq 0 ]]; then
  echo "The contract holds against the server: $(grep -o 'tests="[0-9]*"' "$RESULTS" | head -1 | tr -dc '0-9') scenarios passed."
else
  echo "The server's last lines:" >&2; tail -40 "$LOG" >&2
fi
exit $RESULT
