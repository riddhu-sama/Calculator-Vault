#!/usr/bin/env bash
set -euo pipefail

MODE="${1:---debug}"
GRADLE_CMD="gradle"
if [ -x "./gradlew" ] && [ -f "gradle/wrapper/gradle-wrapper.jar" ]; then
    GRADLE_CMD="./gradlew"
fi

if [ ! -f "local.properties" ] && [ -n "${ANDROID_HOME:-}" ]; then
    echo "sdk.dir=$ANDROID_HOME" > local.properties
fi

echo "==> Running unit tests, lint, and APK build ($MODE) using: $GRADLE_CMD"
if [ "$MODE" = "--release" ]; then
    "$GRADLE_CMD" --no-daemon testDebugUnitTest lintDebug assembleDebug assembleRelease bundleRelease
    echo ""
    echo "==> Artifacts:"
    find app/build/outputs -type f \( -name "*.apk" -o -name "*.aab" \) | sort
else
    "$GRADLE_CMD" --no-daemon testDebugUnitTest lintDebug assembleDebug
    echo ""
    echo "==> Debug APK ready:"
    find app/build/outputs/apk/debug -type f -name "*.apk" | sort
fi
