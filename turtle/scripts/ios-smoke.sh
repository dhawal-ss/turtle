#!/usr/bin/env bash
# Starts the simulator build of Turtle (build-ios.sh --simulator) on an iPhone and an iPad, and
# fails unless it is still running half a minute later with no error of Turtle's own in what it
# printed. For each it keeps a picture of the screen
# and what the app printed, in OUT. This is the only place Turtle runs on iOS before someone
# installs the IPA on a device, so it answers one question: does the app start with Turtle loaded.
# It presses nothing. Usage: ios-smoke.sh APP BUNDLE_ID OUT   (needs macOS with Xcode and jq)
set -euo pipefail
app="$1"
bundle="$2"
out="$3"
settle="${SETTLE_SECONDS:-30}"
mkdir -p "$out"
# simctl hands these paths to the simulator, which has its own working directory.
out="$(cd "$out" && pwd)"
app="$(cd "$app" && pwd)"

# The first available device whose name starts with $1, on the newest iOS runtime installed.
device() {
  xcrun simctl list devices available --json | jq -r --arg prefix "$1" '
    [.devices | to_entries | map(select(.key | test("SimRuntime[.]iOS-"))) | sort_by(.key | [scan("[0-9]+") | tonumber]) | reverse | .[]
      | .value[] | select(.name | startswith($prefix))] | .[0] | "\(.udid) \(.name)"'
}

failed=0
for kind in iPhone iPad; do
  read -r udid name < <(device "$kind")
  [[ -n "$udid" && "$udid" != "null" ]] || { echo "ios-smoke: no $kind simulator is installed" >&2; failed=1; continue; }
  echo "::group::$kind: $name"
  xcrun simctl boot "$udid" || true
  # -b boots it if needed and waits; it prints a line a second while the simulator sets itself up.
  xcrun simctl bootstatus "$udid" -b > /dev/null
  xcrun simctl install "$udid" "$app"
  log="$out/$kind.log"
  launched="$(xcrun simctl launch --stdout="$log" --stderr="$log" "$udid" "$bundle")"
  pid="${launched##*: }"
  echo "ios-smoke: started as process $pid; waiting ${settle}s"
  sleep "$settle"
  xcrun simctl io "$udid" screenshot "$out/$kind.png" || true
  if kill -0 "$pid" 2>/dev/null; then
    echo "ios-smoke: $kind: Turtle is running after ${settle}s"
  else
    echo "::error::Turtle did not stay running on the $kind simulator ($name)"
    failed=1
    # The newest crash report, if the system wrote one: the header and the crashed thread's first frames.
    report="$(ls -t "$HOME"/Library/Logs/DiagnosticReports/*.ips 2>/dev/null | head -n 1 || true)"
    [[ -n "$report" ]] && { echo "ios-smoke: $report"; head -c 6000 "$report"; echo; }
  fi
  echo "ios-smoke: what the app printed (last 80 lines)"
  tail -n 80 "$log" 2>/dev/null || true
  # Turtle logs a background task that died as an error and carries on without it, so the app
  # stays up with a part of it gone (the like watcher, on the first run that started).
  if grep -q '\[Turtle\] ERROR' "$log" 2>/dev/null; then
    echo "::error::Turtle logged an error while starting on the $kind simulator: $(grep -m 1 -A 1 '\[Turtle\] ERROR' "$log" | tr '\n' ' ' | cut -c1-300)"
    failed=1
  fi
  xcrun simctl terminate "$udid" "$bundle" 2>/dev/null || true
  xcrun simctl shutdown "$udid" || true
  echo "::endgroup::"
done
exit "$failed"
