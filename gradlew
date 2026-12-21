#!/usr/bin/env sh
# Lightweight Gradle bootstrap wrapper. Downloads the pinned official Gradle distribution
# when it is not already cached, then forwards all arguments to it.
set -eu
APP_HOME=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
GRADLE_VERSION=8.11.1
GRADLE_HOME_DIR="${GRADLE_USER_HOME:-$HOME/.gradle}/rise-bootstrap/gradle-$GRADLE_VERSION"
GRADLE_BIN="$GRADLE_HOME_DIR/bin/gradle"
if [ ! -x "$GRADLE_BIN" ]; then
  mkdir -p "$(dirname "$GRADLE_HOME_DIR")"
  TMP_ZIP="${TMPDIR:-/tmp}/gradle-$GRADLE_VERSION-$$.zip"
  if command -v curl >/dev/null 2>&1; then
    curl --fail --location --retry 3 "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip" --output "$TMP_ZIP"
  elif command -v wget >/dev/null 2>&1; then
    wget -O "$TMP_ZIP" "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip"
  else
    echo "Error: curl or wget is required to download Gradle." >&2
    exit 1
  fi
  unzip -q "$TMP_ZIP" -d "$(dirname "$GRADLE_HOME_DIR")"
  rm -f "$TMP_ZIP"
fi
exec "$GRADLE_BIN" -p "$APP_HOME" "$@"
