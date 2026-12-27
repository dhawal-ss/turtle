#!/usr/bin/env bash
# Turns the AppImage the build makes into the one Turtle ships: its launcher, menu entry and icon
# are called Turtle, not Metrolist.
#
#   bash turtle/scripts/name-linux-app.sh <AppImage from the build> <AppImage to ship>
#
# The AppImage is unpacked, renamed and packed again with the tool the build used. The launcher finds
# its settings by its own name (lib/app/<name>.cfg), so those are renamed together, as on Windows and
# macOS. The window calls itself Turtle in Main.kt, and the menu entry's StartupWMClass has to match.
#
# Done here and not in the packaging build so no upstream file changes (turtle/HOOKS.md). Linux only.
set -euo pipefail

src="${1:?usage: name-linux-app.sh <AppImage from the build> <AppImage to ship>}"
out="${2:?usage: name-linux-app.sh <AppImage from the build> <AppImage to ship>}"
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

[[ -f "$src" ]] || { echo "error: no AppImage at $src" >&2; exit 1; }
src="$(cd "$(dirname "$src")" && pwd)/$(basename "$src")"
mkdir -p "$(dirname "$out")"
out="$(cd "$(dirname "$out")" && pwd)/$(basename "$out")"
work="$(mktemp -d "$(dirname "$out")/turtle-appimage.XXXXXX")"
trap 'rm -rf "$work"' EXIT

(cd "$work" && "$src" --appimage-extract > /dev/null)
bash "$root/turtle/scripts/name-linux-appdir.sh" "$work/squashfs-root"
rm -f "$out"
# appimagetool puts .DirIcon back.
bash "$root/scripts/build_appimage.sh" --native-appdir "$work/squashfs-root" "$out"
echo "Wrote $out with Turtle inside."
