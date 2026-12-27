#!/usr/bin/env bash
# Starts the app from a Turtle DMG on this Mac and says whether it is still up after half a minute.
# For CI's Mac runners, which is the only Mac Turtle gets started on so far: it proves the bundle
# launches, not that anything in it works.
#
#   bash turtle/scripts/try-mac-app.sh <dmg> <folder for the screenshot and the app's output>
#
# Uses a throwaway home folder, so nothing of the machine's own Turtle or Metrolist data is touched.
set -euo pipefail

dmg="${1:?usage: try-mac-app.sh <dmg> <output folder>}"
out="${2:?usage: try-mac-app.sh <dmg> <output folder>}"
mkdir -p "$out"
work=$(mktemp -d)
mount="$work/mount"
mkdir "$mount" "$work/home"
cleanup() {
  pkill -f "$mount/" > /dev/null 2>&1 || true
  sleep 1
  hdiutil detach "$mount" -force > /dev/null 2>&1 || true
  rm -rf "$work"
}
trap cleanup EXIT

hdiutil attach "$dmg" -mountpoint "$mount" -nobrowse -readonly -noautoopen > /dev/null
ls -la "$mount"
app=$(find "$mount" -maxdepth 1 -name '*.app' -type d | head -n1)
[[ -n "$app" ]] || { echo "error: no app in the DMG" >&2; exit 1; }
echo "App: $(basename "$app")"
/usr/libexec/PlistBuddy -c 'Print :CFBundleName' -c 'Print :CFBundleShortVersionString' -c 'Print :CFBundleIdentifier' "$app/Contents/Info.plist" || true
menu=$(/usr/libexec/PlistBuddy -c 'Print :CFBundleName' "$app/Contents/Info.plist" 2> /dev/null || true)
[[ "$(basename "$app")" == "Turtle.app" && "$menu" == "Turtle" ]] || { echo "error: the app or its menu bar name is not Turtle" >&2; exit 1; }
# Apple silicon refuses to run a bundle whose signature is broken, so say what state it is in.
codesign --verify --strict "$app" && echo "The signature verifies." || echo "The signature does not verify (or there is none)."
launcher=$(find "$app/Contents/MacOS" -maxdepth 1 -type f -perm +111 | head -n1)
[[ -n "$launcher" ]] || { echo "error: no launcher in $app/Contents/MacOS" >&2; exit 1; }
echo "Launcher: $(basename "$launcher")"
grep -h 'Xdock' "$app"/Contents/app/*.cfg || true

# Turtle keeps sign-in secrets in the keychain, and a throwaway home has none, so macOS puts
# "Keychain Not Found" over the window. On CI the throwaway home gets a keychain of its own. Not on
# anyone's own Mac: if macOS ignored HOME here, this would change that person's default keychain.
if [[ -n "${CI:-}" ]]; then
  kc="$work/home/Library/Keychains/login.keychain-db"
  mkdir -p "$(dirname "$kc")"
  (
    export HOME="$work/home"
    security create-keychain -p turtle-try "$kc" &&
      security set-keychain-settings "$kc" &&
      security unlock-keychain -p turtle-try "$kc" &&
      security list-keychains -d user -s "$kc" &&
      security default-keychain -d user -s "$kc"
  ) && echo "The throwaway home has its own keychain." \
    || echo "warning: could not give the throwaway home a keychain; expect a Keychain Not Found dialog in the screenshot"
fi

HOME="$work/home" JAVA_TOOL_OPTIONS="-Duser.home=$work/home" "$launcher" > "$out/mac-start.log" 2>&1 &
sleep 35
screencapture -x "$out/mac-start.png" > /dev/null 2>&1 || echo "No screenshot (no screen to capture)."

# The app restarts itself once at start, so look for any process from the bundle, not the first pid.
if pgrep -f "$app/Contents/" > /dev/null; then
  echo "Turtle is still running 35 s after start."
  grep -c 'Turtle\] runtime started' "$out/mac-start.log" || true
else
  echo "error: Turtle is not running 35 s after start. Its output:" >&2
  tail -n 60 "$out/mac-start.log" >&2 || true
  exit 1
fi
