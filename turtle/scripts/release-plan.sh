#!/usr/bin/env bash
# Decides what a run of turtle-release.yml has to do, and writes it to GITHUB_OUTPUT:
#   release  true when this version is being released: a tag, a version without a tag, a manual run
#   build    true when this run has to build the apps
#   run_id   main's run that already built and tested this commit, for a tag to take the apps from
# Needs GH_TOKEN, VERSION and the variables GitHub sets in every job.
set -euo pipefail

finish() { # <release> <build> <run id>
  { echo "release=$1"; echo "build=$2"; echo "run_id=$3"; } >> "$GITHUB_OUTPUT"
  exit 0
}

if [[ "$GITHUB_REF_TYPE" != tag ]]; then
  if [[ "$GITHUB_EVENT_NAME" == push ]] && git rev-parse --verify -q "refs/tags/v$VERSION" > /dev/null; then
    echo "$VERSION already has a tag, so there is nothing to build. Raise version in turtle/branding.properties for the next release."
    finish false false ""
  fi
  echo "Building $VERSION."
  finish true true ""
fi

runs="repos/$GITHUB_REPOSITORY/actions/workflows/turtle-release.yml/runs?head_sha=$GITHUB_SHA&branch=main&per_page=20"
deadline=$((SECONDS + ${WAIT_SECONDS:-9000}))
# main and the tag may be pushed together, and main's run can take a moment to show up.
grace=$((SECONDS + ${GRACE_SECONDS:-60}))
while :; do
  waiting=
  seen=
  while read -r id status; do
    [[ -n "$id" ]] || continue
    seen=1
    ready=$(gh api "repos/$GITHUB_REPOSITORY/actions/runs/$id/artifacts?per_page=100" \
      --jq '[.artifacts[] | select(.name == "turtle-release" and (.expired | not))] | length')
    # The pack is there before the run is over: the iPhone app is still being built then.
    if (( ready == 0 )); then
      [[ "$status" == completed ]] || waiting=$id
    else
      echo "Run $id already built and tested this commit; using its files."
      finish true false "$id"
    fi
  done < <(gh api "$runs" --jq '.workflow_runs[] | "\(.id) \(.status)"' | tr -d '\r')
  if [[ -z "$seen" ]] && (( SECONDS < grace )); then
    sleep 10
    continue
  fi
  [[ -n "$waiting" ]] || break
  if (( SECONDS >= deadline )); then
    echo "::error::Run $waiting is still building this commit. Re-run this one when it is done."
    exit 1
  fi
  echo "Run $waiting is still building this commit; looking again in 30 seconds."
  sleep 30
done
echo "main has no finished build of this commit, so this run builds the apps."
finish true true ""
