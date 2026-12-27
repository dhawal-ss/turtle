#!/usr/bin/env bash
# Checks name-linux-appdir.sh on a stand-in for the unpacked AppImage, made from the launcher script
# and AppRun the build uses. Starts no window and no Java.   bash turtle/scripts/test-name-linux.sh
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
fail() { echo "FAIL: $1" >&2; exit 1; }

app="$work/app"
mkdir -p "$app/bin" "$app/lib/app"
tr -d '\r' < "$root/scripts/linux-appimage-apprun.sh" > "$app/AppRun"
tr -d '\r' < "$root/desktopApp/packaging-launchers.gradle.kts" > "$work/gradle"
sed -n '/^\[Desktop Entry\]$/,/^MimeType=/p' "$work/gradle" > "$app/Metrolist.desktop"
printf '#!/bin/sh\nDIR="$(cd "$(dirname "$(readlink -f "$0")")" && pwd)"\n%s\n' "$(grep -F 'exec "$DIR/Metrolist.bin"' "$work/gradle")" > "$app/bin/Metrolist"
printf '#!/bin/sh\nprintf "%%s|%%s\\n" "$1" "${METROLIST_LAUNCHER:-}" > "$TEST_LOG"\n' > "$app/bin/Metrolist.bin"
printf icon > "$app/Metrolist.png"
printf icon > "$app/lib/Metrolist.png"
for cfg in lib/app/Metrolist.cfg lib/app/Metrolist.bin.cfg bin/Metrolist.bin.cfg; do echo cfg > "$app/$cfg"; done
chmod +x "$app/AppRun" "$app/bin/Metrolist" "$app/bin/Metrolist.bin"
bash "$root/turtle/scripts/name-linux-appdir.sh" "$app"
[[ -f "$app/lib/app/Turtle.bin.cfg" && -f "$app/lib/app/Turtle.cfg" && -f "$app/lib/Turtle.png" ]] || fail "a file kept its name"

export HOME="$work/home" XDG_DATA_HOME="$work/data" XDG_DATA_DIRS="$work/system" TEST_LOG="$work/log"
unset DESKTOPINTEGRATION METROLIST_LAUNCHER APPDIR
apps="$XDG_DATA_HOME/applications"
image="$work/my music/Turtle.AppImage"
mkdir -p "$apps" "$(dirname "$image")" "$XDG_DATA_HOME/icons/hicolor/512x512/apps"
touch "$image"
run() { rm -f "$TEST_LOG"; APPIMAGE="$1" "$app/AppRun" song; }

# 0.1.3's entry goes, its icon too, and the new one starts this file.
old="$apps/Metrolist.desktop"
oldicon="$XDG_DATA_HOME/icons/hicolor/512x512/apps/Metrolist.png"
printf '[Desktop Entry]\nName=Turtle\nExec=env "/elsewhere" %%u\nX-Metrolist-AppImage=true\n' > "$old"
touch "$oldicon"
run "$image"
[[ "$(cat "$TEST_LOG")" == "song|" ]] || fail "the app did not start with its argument"
grep -qxF "Exec=env \"$image\" %u" "$apps/Turtle.desktop" || fail "the entry does not start this file"
grep -qx 'Name=Turtle' "$apps/Turtle.desktop" && grep -qx 'StartupWMClass=Turtle' "$apps/Turtle.desktop" || fail "the entry has another name"
[[ ! -e "$old" && ! -e "$oldicon" ]] || fail "0.1.3's entry is still there"

# 0.1.0's entry still said Metrolist, but it starts this same file.
printf '[Desktop Entry]\nName=Metrolist\nExec=env "%s" %%u\nX-Metrolist-AppImage=true\n' "$image" > "$old"
run "$image"
[[ ! -e "$old" ]] || fail "0.1.0's entry is still there"

# Metrolist's own entry stays, and so does one somebody wrote by hand.
printf '[Desktop Entry]\nName=Metrolist\nExec=env "/apps/Metrolist.AppImage" %%u\nX-Metrolist-AppImage=true\n' > "$old"
run "$image"; [[ -f "$old" ]] || fail "Metrolist's own entry was removed"
printf '[Desktop Entry]\nName=Turtle\n' > "$old"
run "$image"; [[ -f "$old" ]] || fail "a hand-made entry was removed"

# Unpacked, there is no AppImage: the app is told where its launcher script is.
run ""
[[ "$(cat "$TEST_LOG")" == "song|$(cd "$app/bin" && pwd)/Turtle" ]] || fail "unpacked, the app got $(cat "$TEST_LOG")"
echo "name-linux-appdir.sh: all checks passed"
