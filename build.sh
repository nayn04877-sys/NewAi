#!/usr/bin/env bash
# ForgeLab AI — debug build with dependency + test validation.
set -euo pipefail

cd "$(dirname "$0")"

if [ -f local.properties ] && ! grep -q '^sdk.dir=' local.properties; then
  echo "local.properties exists without sdk.dir; add sdk.dir=/path/to/Android/Sdk" >&2
fi
if [ ! -f local.properties ]; then
  SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  if [ -n "$SDK" ]; then printf 'sdk.dir=%s\n' "$SDK" > local.properties; fi
fi

JAVA_MAJOR="$(java -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1)"
if [ -n "${JAVA_MAJOR:-}" ] && [ "$JAVA_MAJOR" -lt 17 ]; then
  echo "JDK 17 or newer is required (found $JAVA_MAJOR)." >&2
  exit 1
fi

./gradlew --no-daemon :app:testDebugUnitTest --stacktrace
./gradlew --no-daemon :app:assembleDebug --stacktrace

APK="app/build/outputs/apk/debug/app-debug.apk"
if [ -f "$APK" ]; then
  echo "Build OK: $APK"
else
  echo "Build finished but $APK is missing." >&2
  exit 1
fi
