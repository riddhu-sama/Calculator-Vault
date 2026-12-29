#!/usr/bin/env bash
set -euo pipefail

SDK_ROOT="${ANDROID_HOME:-$HOME/android-sdk}"
CMDLINE_DIR="$SDK_ROOT/cmdline-tools"
ZIP_PATH="/tmp/commandlinetools-linux.zip"
SDK_URL="https://dl.google.com/android/repository/commandlinetools-linux_latest.zip"

echo "==> Installing Android SDK Command-Line Tools into: $SDK_ROOT"
mkdir -p "$CMDLINE_DIR"

if [ ! -x "$CMDLINE_DIR/latest/bin/sdkmanager" ]; then
    sudo apt-get update -qq && sudo apt-get install -y -qq unzip curl >/dev/null
    curl -fsSL "$SDK_URL" -o "$ZIP_PATH"
    rm -rf "$CMDLINE_DIR/latest" "$CMDLINE_DIR/cmdline-tools"
    unzip -q "$ZIP_PATH" -d "$CMDLINE_DIR"
    mv "$CMDLINE_DIR/cmdline-tools" "$CMDLINE_DIR/latest"
    rm -f "$ZIP_PATH"
fi

export ANDROID_HOME="$SDK_ROOT"
export ANDROID_SDK_ROOT="$SDK_ROOT"
export PATH="$CMDLINE_DIR/latest/bin:$SDK_ROOT/platform-tools:$PATH"

echo "==> Accepting Android SDK licenses"
yes | sdkmanager --sdk_root="$SDK_ROOT" --licenses >/dev/null || true

echo "==> Installing platform-tools, android-36, build-tools;36.0.0"
sdkmanager --sdk_root="$SDK_ROOT" \
    "platform-tools" \
    "platforms;android-36" \
    "build-tools;36.0.0"

echo "==> Writing local.properties"
echo "sdk.dir=$SDK_ROOT" > local.properties

if [ ! -f "./gradlew" ] && command -v gradle >/dev/null 2>&1; then
    echo "==> Generating Gradle Wrapper (8.13)"
    gradle wrapper --gradle-version 8.13 --no-daemon
    chmod +x ./gradlew
fi

echo "==> Setup complete. Run: bash scripts/build-apk.sh"
