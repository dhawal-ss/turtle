#!/usr/bin/env bash
# Adds the iPhone app to a release that is already there, with its line in SHA256SUMS. The app is
# still being built when the release is made, so this waits for it. A build that failed is an error
# here and nothing else: the release stays as it is.
# Needs GH_TOKEN, TAG, RUN_ID (the run that builds the app) and GITHUB_REPOSITORY.
set -euo pipefail
api="repos/$GITHUB_REPOSITORY/actions/runs/$RUN_ID"
deadline=$((SECONDS + ${WAIT_SECONDS:-9000}))
until (( $(gh api "$api/artifacts?per_page=100" --jq '[.artifacts[] | select(.name == "turtle-ios" and (.expired | not))] | length') > 0 )); do
  result=$(gh api "$api/jobs?per_page=100" --jq '.jobs[] | select(.name == "Unsigned iOS app") | .conclusion // "running"')
  if [[ "$result" != running && "$result" != success && -n "$result" ]]; then
    echo "::error::The iPhone app did not build ($result), so $TAG does not have it. Re-run that job in run $RUN_ID, then this one."
    exit 1
  fi
  (( SECONDS < deadline )) || { echo "::error::The iPhone app is still not there. Re-run this job when run $RUN_ID has built it."; exit 1; }
  echo "The iPhone app is still being built in run $RUN_ID; looking again in a minute."
  sleep 60
done
work=$(mktemp -d)
cd "$work"
gh run download "$RUN_ID" --repo "$GITHUB_REPOSITORY" --name turtle-ios --dir .
gh release download "$TAG" --repo "$GITHUB_REPOSITORY" --pattern SHA256SUMS --dir .
sed -i '/ [ *]\?Turtle-ios\.ipa$/d' SHA256SUMS
sha256sum Turtle-ios.ipa >> SHA256SUMS
gh release upload "$TAG" Turtle-ios.ipa SHA256SUMS --clobber --repo "$GITHUB_REPOSITORY"
cat SHA256SUMS
