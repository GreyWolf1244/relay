#!/usr/bin/env bash
# Publish a Relay WATCH release through its own Uplink channel ("Uplink - Relay Watch").
#   ./publish_watch.sh release/Relay-Watch-1.0.1.apk "What changed"
# Bump versionCode/versionName in wear/build.gradle.kts first; sign the ci-out wear APK with keystore/relay-release.jks.
set -euo pipefail
cd "$(dirname "$0")"
APK=${1:?usage: ./publish_watch.sh <apk> <note>...}; shift
ARGS=()
for n in "$@"; do ARGS+=(--note "$n"); done
exec uplink/publish.sh \
  --manifest 1NNsyi71cJVa3VOr3YlEF9im-5smgPwc_ \
  --folder 1rM2gkCcZCg8VUoiDdaSFlAts_afCK7gw \
  --signer f1185ae61a2fa433f4795f1f4ced60d9f9b73ae1c41e03880bc2fc11e1fbd761 \
  --app "Relay Watch" --channel stable \
  --apk "$APK" "${ARGS[@]+"${ARGS[@]}"}"
