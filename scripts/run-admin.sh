#!/usr/bin/env bash
# Builds the admin portal for the browser and serves it from the maid-booking server at
# http://localhost:8080/admin/. Called by `./gradlew runAdmin`.
# The server folder defaults to ../maid-booking; set MAID_BOOKING_DIR to use another. The server runs in its `dev`
# profile (demo sign-in code 123456, built-in secrets), which it needs to start without production settings.
# Extra arguments go to the server, e.g. `scripts/run-admin.sh --spring.profiles.active=dev,postgres` to keep data
# in PostgreSQL, or `--booking-changes.on-the-way-from-minutes=10080`. Stop it with Ctrl+C.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT=$(pwd)
SERVER="${MAID_BOOKING_DIR:-$ROOT/../maid-booking}"
PORTAL="$ROOT/admin/build/dist/wasmJs/productionExecutable"

if [[ ! -f "$SERVER/pom.xml" ]]; then
  echo "No maid-booking server at $SERVER. Set MAID_BOOKING_DIR to its folder." >&2; exit 1
fi

./gradlew -q :admin:wasmJsBrowserDistribution

JAR=$(find "$SERVER/target" -maxdepth 1 -name "maid-booking-*.jar" 2>/dev/null | head -1 || true)
if [[ -z "$JAR" ]]; then
  (cd "$SERVER" && ./mvnw -q -DskipTests package)
  JAR=$(find "$SERVER/target" -maxdepth 1 -name "maid-booking-*.jar" | head -1)
fi

echo "Admin portal: http://localhost:8080/admin/  (demo admin 9000000099, code 123456)"
PROFILE=(--spring.profiles.active=dev)
for arg in "$@"; do [[ "$arg" == --spring.profiles.active=* ]] && PROFILE=(); done
exec java -jar "$JAR" --admin.portal-dir="$PORTAL" ${PROFILE[@]+"${PROFILE[@]}"} "$@"
