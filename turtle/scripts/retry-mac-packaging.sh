#!/usr/bin/env bash
# Runs the Mac packaging build, and runs it again if it fails. Up to three goes.
#
#   bash turtle/scripts/retry-mac-packaging.sh ./gradlew :desktopApp:packageReleaseDmg ...
#
# Upstream's last packaging step opens the DMG in Finder to lay out its window, and on CI's Intel
# Macs that step sometimes fails ("osascript failed", "Could not detach DMG"). It is upstream's
# code, so it is not changed here (turtle/HOOKS.md); a second run only repeats what failed.
# Between runs, whatever the failed one left mounted is detached and Finder is restarted.
# That step also keeps its tools' own errors out of the build's output, so what they wrote to
# Gradle's log is printed here after a failure.
set -uo pipefail

(( $# > 0 )) || { echo "usage: retry-mac-packaging.sh <command> [arguments]" >&2; exit 2; }
tries=3
for (( n = 1; n <= tries; n++ )); do
  "$@" && exit 0
  status=$?
  echo "::warning::Mac packaging failed on try $n of $tries."

  log=$(ls -t "${GRADLE_USER_HOME:-$HOME/.gradle}"/daemon/*/daemon-*.out.log 2> /dev/null | head -n1)
  if [[ -n "$log" ]]; then
    # The end of the log is only Gradle shutting down, so pick out what the Mac tools said.
    echo "What hdiutil and osascript said in $log:"
    grep -iE 'hdiutil|osascript|execution error|resource busy|could not detach' "$log" | tail -n 20 || echo "  nothing"
  fi
  (( n < tries )) || exit "$status"

  # A DMG the failed step could not detach, or one the packaging tool left in /Volumes.
  mount | sed -nE 's/^.* on (.*(desktopApp\/build\/|\/Volumes\/Metrolist).*) \(.*$/\1/p' | while IFS= read -r point; do
    echo "Detaching $point"
    hdiutil detach "$point" -force || true
  done
  killall Finder 2> /dev/null || true
  sleep 10
done
