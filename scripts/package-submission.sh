#!/usr/bin/env bash
# Builds the submission zip: the whole project without build output, plus the customer app's debug APK in its root.
#
#   scripts/package-submission.sh [output.zip]     (default: ../maid-on-demand-submission.zip)
#
# The APK is built for the built-in backend (no server needed), whatever gradle.properties says. Left out: build
# folders, Gradle and Kotlin caches, IDE files, Xcode DerivedData, node_modules and local.properties (it holds this
# machine's SDK path). The project has no Git history: the owner asked for no Git use (see README).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="${1:-$ROOT/../maid-on-demand-submission.zip}"
case "$OUT" in /*) ;; *) OUT="$PWD/$OUT" ;; esac
NAME="$(basename "$ROOT")"
APK_NAME="MaidOnDemand-debug.apk"

cd "$ROOT"
./gradlew -q -Pmaid.backend=builtin :androidApp:assembleDebug
APK="$ROOT/androidApp/build/outputs/apk/debug/androidApp-debug.apk"

STAGE="$(mktemp -d)"
trap 'rm -rf "$STAGE"' EXIT
rsync -a \
  --exclude='build/' --exclude='.gradle/' --exclude='.kotlin/' --exclude='.idea/' --exclude='DerivedData/' \
  --exclude='node_modules/' --exclude='xcuserdata/' --exclude='local.properties' --exclude='.DS_Store' \
  --exclude='*.iml' \
  "$ROOT/" "$STAGE/$NAME/"
cp "$APK" "$STAGE/$NAME/$APK_NAME"

mkdir -p "$(dirname "$OUT")"
rm -f "$OUT"
(cd "$STAGE" && zip -qr -X "$OUT" "$NAME")
echo "Wrote $OUT ($(du -h "$OUT" | cut -f1)), with $APK_NAME in the project root."
