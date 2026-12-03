#!/usr/bin/env bash
set -euo pipefail

SDK_ROOT="$HOME/android-sdk"
CMDLINE_ZIP="commandlinetools-linux-15859902_latest.zip"
CMDLINE_URL="https://dl.google.com/android/repository/${CMDLINE_ZIP}"

if [ ! -x "$SDK_ROOT/cmdline-tools/latest/bin/sdkmanager" ]; then
  mkdir -p "$SDK_ROOT"
  curl -fL "$CMDLINE_URL" -o /tmp/cmdline-tools.zip
  unzip -q /tmp/cmdline-tools.zip -d "$SDK_ROOT"
  mkdir -p "$SDK_ROOT/cmdline-tools/latest"
  mv "$SDK_ROOT/cmdline-tools/bin" "$SDK_ROOT/cmdline-tools/lib" "$SDK_ROOT/cmdline-tools/NOTICE.txt" "$SDK_ROOT/cmdline-tools/source.properties" "$SDK_ROOT/cmdline-tools/latest/"
  rm -f /tmp/cmdline-tools.zip
fi

grep -q 'ANDROID_HOME' "$HOME/.bashrc" || cat << 'ENVEOF' >> "$HOME/.bashrc"
export ANDROID_HOME="$HOME/android-sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
ENVEOF

export ANDROID_HOME="$SDK_ROOT"
export ANDROID_SDK_ROOT="$SDK_ROOT"
export PATH="$SDK_ROOT/cmdline-tools/latest/bin:$SDK_ROOT/platform-tools:$PATH"

yes | sdkmanager --licenses >/dev/null
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0" "build-tools;34.0.0"
