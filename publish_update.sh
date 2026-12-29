#!/usr/bin/env bash
# Publish a Relay release through Uplink (every installed Relay sees it under Settings -> Updates).
#
#   ./publish_update.sh release/Relay-1.1.0.apk "What changed" "Another change"
#
# Bump versionCode/versionName in app/build.gradle.kts first, build the unsigned release on CI (ci-out branch),
# then sign with keystore/relay-release.jks (the same key as always). Needs gws signed in to
# fyrefox.drew@gmail.com (the Drive that owns the files).
set -euo pipefail
cd "$(dirname "$0")"
APK=${1:?usage: ./publish_update.sh <apk> <note>...}; shift
ARGS=()
for n in "$@"; do ARGS+=(--note "$n"); done
exec uplink/publish.sh \
  --manifest 1c4IxNuwMLfjxKg8VX7FCFSzo9X7eF2mn \
  --folder 1jDMRE3NhIcQozLEwxw-jvD1DPou3wd50 \
  --signer f1185ae61a2fa433f4795f1f4ced60d9f9b73ae1c41e03880bc2fc11e1fbd761 \
  --app Relay --channel stable \
  --apk "$APK" "${ARGS[@]+"${ARGS[@]}"}"
