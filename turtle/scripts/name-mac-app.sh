#!/usr/bin/env bash
# Turns the DMG the build makes into the one Turtle ships: the app inside is Turtle.app, not
# Metrolist.app.
#
#   bash turtle/scripts/name-mac-app.sh <dmg from the build> <dmg to ship>
#
# Only the bundle's folder is renamed. Nothing inside it changes, so its signature stays as the
# build made it (checked below). The name in the menu bar and the Dock comes from
# turtle/scripts/mac-package-version.init.gradle.
#
# Done here and not in the packaging build because upstream's own DMG step looks for
# "Metrolist.app" by name, and changing that needs upstream lines (turtle/HOOKS.md).
# Runs on macOS only (hdiutil, codesign, Finder).
set -euo pipefail

src="${1:?usage: name-mac-app.sh <dmg from the build> <dmg to ship>}"
out="${2:?usage: name-mac-app.sh <dmg from the build> <dmg to ship>}"
old="Metrolist.app"
new="Turtle.app"

[[ -f "$src" ]] || { echo "error: no DMG at $src" >&2; exit 1; }
mkdir -p "$(dirname "$out")"
work=$(mktemp -d "$(cd "$(dirname "$out")" && pwd)/turtle-dmg.XXXXXX")
mount="$work/mount"
attached=0
detach() {
  (( attached )) || return 0
  for _ in 1 2 3 4 5; do
    if hdiutil detach "$mount" -force > /dev/null 2>&1; then attached=0; return 0; fi
    sleep 1
  done
  return 1
}
cleanup() { detach || true; rm -rf "$work"; }
trap cleanup EXIT

hdiutil convert "$src" -format UDRW -o "$work/writable.dmg" > /dev/null
mkdir "$mount"
attached=1
hdiutil attach "$work/writable.dmg" -mountpoint "$mount" -nobrowse -noautoopen > /dev/null

[[ -d "$mount/$old" ]] || { echo "error: the DMG has no $old, so its layout changed. Read this script again before shipping." >&2; ls -la "$mount" >&2; exit 1; }
[[ ! -e "$mount/$new" ]] || { echo "error: the DMG already has $new" >&2; exit 1; }

signed=0
codesign --verify --deep --strict "$mount/$old" 2> /dev/null && signed=1
mv "$mount/$old" "$mount/$new"
if (( signed )); then
  codesign --verify --deep --strict "$mount/$new" || { echo "error: renaming the bundle broke its signature" >&2; exit 1; }
  echo "The signature still verifies after the rename."
else
  echo "The bundle had no signature that verifies, before or after the rename."
fi

# Finder remembers where each icon sits by its name, so the renamed app would lose its place on the
# DMG's background. Put it back where upstream's artwork expects the app (packaging-integrity.gradle.kts).
if ! osascript - "$mount" "$new" << 'APPLESCRIPT'
on run argv
  set mountPath to item 1 of argv
  set appName to item 2 of argv
  -- Outside the Finder block: Finder does not understand "POSIX file" with a variable.
  set mountAlias to (POSIX file mountPath) as alias
  tell application "Finder"
    set targetDisk to disk of mountAlias
    open targetDisk
    set theWindow to container window of targetDisk
    set current view of theWindow to icon view
    set position of item appName of targetDisk to {163, 200}
    update targetDisk without registering applications
    delay 3
    close theWindow
  end tell
end run
APPLESCRIPT
then
  echo "warning: could not place $new on the DMG's background; it opens with the icon somewhere else" >&2
fi

sync
detach || { echo "error: could not detach $mount" >&2; exit 1; }
rm -f "$out"
# ULMO, as upstream's own DMG step writes it.
hdiutil convert "$work/writable.dmg" -format ULMO -o "$work/shipped.dmg" > /dev/null
mv "$work/shipped.dmg" "$out"
echo "Wrote $out with $new inside."
