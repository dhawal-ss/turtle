#!/usr/bin/env bash
# Selects the newest released Xcode on a GitHub Mac runner, for the jobs that build Turtle's iOS app
# on the Intel Mac. That runner starts with an older Xcode than the Apple Silicon one, and upstream's
# iOS code needs the iOS 26 SDK (it uses MPMediaItemAnimatedArtwork), so the default there fails
# with "cannot find type". Run it before Gradle: Kotlin/Native reads the selected Xcode too.
#
#   select-xcode.sh [oldest major version that will do, default 26]
set -euo pipefail

need="${1:-26}"
ls -d /Applications/Xcode*.app 2>/dev/null || true
# Released versions only (Xcode_26.2.app), not betas (Xcode_27.0_beta.app).
newest="$(ls -d /Applications/Xcode_*.app 2>/dev/null | grep -E '/Xcode_[0-9]+(\.[0-9]+)*\.app$' | sort -V | tail -n 1 || true)"
[[ -n "$newest" ]] || { echo "select-xcode: this runner has no /Applications/Xcode_<version>.app" >&2; exit 1; }
major="$(basename "$newest" .app)"
major="${major#Xcode_}"
major="${major%%.*}"
if (( major < need )); then
  echo "select-xcode: the newest Xcode here is $newest, and upstream's iOS code needs Xcode $need or newer" >&2
  exit 1
fi
sudo xcode-select -s "$newest/Contents/Developer"
xcodebuild -version
xcrun --sdk iphoneos --show-sdk-path
# For the caller's cache keys: Kotlin/Native's library caches belong to one Xcode version.
if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
  echo "version=$(basename "$newest" .app | sed 's/^Xcode_//')" >> "$GITHUB_OUTPUT"
fi
