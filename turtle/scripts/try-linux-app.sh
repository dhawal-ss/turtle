#!/usr/bin/env bash
# Starts Turtle's AppImage on a screen that isn't there and says whether it is still up after half a
# minute, and what its window and menu entry are called. For CI's Linux runner, which is the only
# Linux Turtle gets started on so far: it proves the app starts, not that anything in it works.
#
#   bash turtle/scripts/try-linux-app.sh <AppImage> <folder for the screenshot and the app's output>
#
# Needs Xvfb and x11-utils. Uses a throwaway home folder.
set -euo pipefail

app="$(cd "$(dirname "${1:?usage: try-linux-app.sh <AppImage> <output folder>}")" && pwd)/$(basename "$1")"
out="${2:?usage: try-linux-app.sh <AppImage> <output folder>}"
mkdir -p "$out"
work="$(mktemp -d)"
pids=()
cleanup() {
  pkill -f "$work/tmp/" > /dev/null 2>&1 || true
  for pid in "${pids[@]}"; do kill "$pid" > /dev/null 2>&1 || true; done
  sleep 1
  rm -rf "$work" || true
}
trap cleanup EXIT

export DISPLAY=:97 HOME="$work/home" TMPDIR="$work/tmp"
unset WAYLAND_DISPLAY XDG_DATA_HOME XDG_CONFIG_HOME XDG_STATE_HOME XDG_CACHE_HOME DESKTOPINTEGRATION
mkdir -p "$HOME" "$TMPDIR"
Xvfb "$DISPLAY" -screen 0 1280x800x24 > /dev/null 2>&1 &
pids+=($!)
sleep 2
# CI has no FUSE to mount an AppImage with, so it unpacks itself first.
APPIMAGE_EXTRACT_AND_RUN=1 "$app" > "$out/linux-start.log" 2>&1 &
pids+=($!)
sleep 45

import -window root "$out/linux-start.png" > /dev/null 2>&1 || echo "No screenshot."
if ! pgrep -f 'Turtle\.bin' > /dev/null; then
  echo "error: Turtle is not running 45 s after start. Its output:" >&2
  tail -n 60 "$out/linux-start.log" >&2 || true
  exit 1
fi
echo "Turtle is still running 45 s after start."
windows="$(xwininfo -root -tree)"
echo "$windows" > "$out/linux-windows.txt"
grep -E '"[^"]*" "Turtle"\)' <<< "$windows" | head -n 5 || { echo "error: no window of class Turtle:" >&2; echo "$windows" >&2; exit 1; }
entry="$HOME/.local/share/applications/Turtle.desktop"
[[ -f "$entry" ]] || { echo "error: no menu entry at $entry" >&2; exit 1; }
cat "$entry"
