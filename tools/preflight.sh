#!/bin/sh
# Everything release.yml runs, locally, before a tag is made, from a clean clone of a commit (default origin/main):
# unit tests, lint and the release APK and AAB (R8). Without the signing key, so the output is unsigned.
# Usage: tools/preflight.sh [ref]
set -eu
repo="$(cd "$(dirname "$0")/.." && pwd)"
git -C "$repo" fetch -q origin
sha="$(git -C "$repo" rev-parse --verify "${1:-origin/main}^{commit}")"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
trap 'exit 1' INT TERM
step() { printf '\n=== %s\n' "$1"; }

export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
PATH="/opt/homebrew/opt/rustup/bin:$HOME/.cargo/bin:$PATH"
unset REMIO_KEYSTORE_FILE

step "clean clone of $sha"
git clone -q --no-checkout "$repo" "$tmp/src"
git -C "$tmp/src" checkout -q "$sha"
git -C "$tmp/src" submodule update -q --init
cd "$tmp/src"
# the release build has push: use the local google-services.json when there is one (never in the repo)
[ ! -f "$repo/app/google-services.json" ] || cp "$repo/app/google-services.json" app/

step "Gradle wrapper checksum"
shasum -a 256 -c gradle/wrapper/gradle-wrapper.jar.sha256

step "tests and lint"
./gradlew :core:testDebugUnitTest :app:testDebugUnitTest :app:lintDebug --no-daemon --no-build-cache

step "release APK and AAB"
./gradlew :app:assembleRelease :app:bundleRelease --no-daemon --no-build-cache

step "PREFLIGHT PASSED for $sha"
