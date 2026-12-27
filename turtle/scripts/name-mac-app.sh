#!/usr/bin/env bash
# Turns the DMG the build makes into the one Turtle ships: the app inside is Turtle.app, not
# Metrolist.app.
#
#   bash turtle/scripts/name-mac-app.sh <dmg from the build> <dmg to ship>
#
# The bundle's folder is renamed, its Info.plist gets Turtle's names and id, and the launcher inside
# is Contents/MacOS/Turtle. The launcher finds its settings by its own name (Contents/app/<name>.cfg),
# so the two are renamed together, as on Windows. All that breaks the build's ad hoc signature, so
# the bundle is signed again the same way (ad hoc) and checked.
#
# Done here and not in the packaging build because upstream's own DMG step looks for
# "Metrolist.app" by name, and changing that needs upstream lines (turtle/HOOKS.md).
# Runs on macOS only (hdiutil, codesign, Finder).
set -euo pipefail

src="${1:?usage: name-mac-app.sh <dmg from the build> <dmg to ship>}"
out="${2:?usage: name-mac-app.sh <dmg from the build> <dmg to ship>}"
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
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

# What kind of signature the build left: none, ad hoc (made on the spot, tied to no one), or a real
# identity. The name in the menu bar is in Info.plist, and changing that file breaks any signature,
# so the bundle is signed again afterwards. That is only possible for an ad hoc one.
details=$(codesign -dv "$mount/$old" 2>&1) && kind=identity || kind=none
grep -q '^Signature=adhoc' <<< "$details" && kind=adhoc
echo "Signature from the build: $kind"
if [[ "$kind" == identity ]]; then
  echo "error: the build signed $old with a real identity. Renaming has to happen before that signing now; this script cannot do it afterwards." >&2
  exit 1
fi
deep=0
codesign --verify --deep --strict "$mount/$old" 2> /dev/null && deep=1

mv "$mount/$old" "$mount/$new"
app="$mount/$new"
plist="$app/Contents/Info.plist"
buddy=/usr/libexec/PlistBuddy
for file in "$app/Contents/MacOS/Metrolist" "$app/Contents/app/Metrolist.cfg"; do
  [[ -f "$file" ]] || { echo "error: the bundle has no ${file#"$app"/}, so its layout changed. Read this script again before shipping." >&2; exit 1; }
done
mv "$app/Contents/MacOS/Metrolist" "$app/Contents/MacOS/Turtle"
mv "$app/Contents/app/Metrolist.cfg" "$app/Contents/app/Turtle.cfg"
"$buddy" -c 'Set :CFBundleExecutable Turtle' "$plist"
# The icon file, and the line that points at it.
if [[ -f "$app/Contents/Resources/Metrolist.icns" ]]; then
  mv "$app/Contents/Resources/Metrolist.icns" "$app/Contents/Resources/Turtle.icns"
  "$buddy" -c 'Set :CFBundleIconFile Turtle.icns' "$plist"
fi
# Its own id, so macOS never takes Turtle and Metrolist for the same app.
"$buddy" -c "Set :CFBundleIdentifier $(sed -n 's/^androidApplicationId=//p' "$here/../branding.properties" | tr -d '\r').desktop" "$plist"
"$buddy" -c 'Set :CFBundleURLTypes:0:CFBundleURLName Turtle URL' "$plist"
# CFBundleName is the bold name in the menu bar. The other one is the sentence macOS shows when it
# asks whether Turtle may look for devices on the local network.
"$buddy" -c 'Set :CFBundleName Turtle' "$plist"
# The name and the copyright line in Get Info and About, where the build wrote them.
for entry in 'CFBundleDisplayName Turtle' 'NSHumanReadableCopyright © 2026 Turtle Player contributors, GPL-3.0'; do
  if "$buddy" -c "Print :${entry%% *}" "$plist" > /dev/null 2>&1; then "$buddy" -c "Set :$entry" "$plist"; fi
done
if "$buddy" -c 'Print :NSLocalNetworkUsageDescription' "$plist" > /dev/null 2>&1; then
  "$buddy" -c 'Set :NSLocalNetworkUsageDescription Turtle uses the local network to find and control casting devices.' "$plist"
fi
# Java's error logs go where Turtle keeps them (TurtleDesktopPaths), not where Metrolist does. When the
# two differ upstream starts the app a second time, at every start.
for cfg in "$app"/Contents/app/*.cfg; do
  [[ -f "$cfg" ]] || continue
  sed -i '' 's#\$HOME/\.local/state/metrolist/logs/#$HOME/.turtleplayer/state/metrolist/logs/#' "$cfg"
done
grep -qF 'ErrorFile=$HOME/.turtleplayer/state/metrolist/logs/' "$app"/Contents/app/*.cfg \
  || echo "warning: the launcher's error log path did not change, so Turtle still starts twice" >&2
plutil -lint "$plist" > /dev/null || { echo "error: Info.plist is not valid after the edit" >&2; exit 1; }
icon="$("$buddy" -c 'Print :CFBundleIconFile' "$plist")"
[[ -f "$app/Contents/Resources/$icon" ]] || { echo "error: Info.plist names the icon $icon, which is not in the bundle" >&2; exit 1; }
# What stays is lowercase: the link schemes.
if plutil -convert xml1 -o - "$plist" | grep -E '<string>[^<]*Metrolist'; then
  echo "error: Info.plist still says Metrolist (above)" >&2
  exit 1
fi

if [[ "$kind" == adhoc ]]; then
  # Only the outer seal is made again. Everything nested (the Java runtime, the libraries) keeps the
  # signature the build gave it.
  codesign --force --sign - --preserve-metadata=entitlements,flags "$app"
  codesign --verify --strict "$app" || { echo "error: the bundle does not verify after signing it again" >&2; exit 1; }
  if (( deep )); then
    codesign --verify --deep --strict "$app" || { echo "error: the bundle verified in depth before the rename and does not now" >&2; exit 1; }
  fi
  echo "Signed again (ad hoc) and it verifies."
else
  echo "The build left the bundle unsigned, so it stays unsigned."
fi
echo "Menu bar name: $("$buddy" -c 'Print :CFBundleName' "$plist")"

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
