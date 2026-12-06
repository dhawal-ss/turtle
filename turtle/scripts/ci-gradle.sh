#!/usr/bin/env bash
# Runs ./gradlew with the arguments it is given, for CI.
#
# Maven Central now and then answers a CI runner with "429 Too Many Requests", and the build then
# fails before it has compiled anything. When a run fails and its output shows a download failing,
# this waits and tries again, up to three runs in all. Any other failure, a failing test included,
# is reported at once.
# Usage: bash turtle/scripts/ci-gradle.sh <gradle arguments>   (from the repository root)
set -uo pipefail
log=$(mktemp)
trap 'rm -f "$log"' EXIT
for attempt in 1 2 3; do
  ./gradlew "$@" 2>&1 | tee "$log"
  status=${PIPESTATUS[0]}
  if (( status == 0 )); then exit 0; fi
  if (( attempt == 3 )) || ! grep -qE 'Too Many Requests|Could not (GET|HEAD) |Connection reset|Read timed out|connect timed out' "$log"; then
    exit "$status"
  fi
  wait_s=$(( attempt * 60 ))
  echo "::warning::A dependency download failed (run $attempt of 3). Trying again in $wait_s s."
  sleep "$wait_s"
done
