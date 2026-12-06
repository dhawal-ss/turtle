#!/usr/bin/env bash
# Self-test for check-hooks.sh on a throwaway repository: no network, nothing outside a temp folder.
# Usage: bash turtle/scripts/test-check-hooks.sh   (from anywhere)
set -euo pipefail
script="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/check-hooks.sh"
repo=$(mktemp -d)
trap 'rm -rf "$repo"' EXIT
cd "$repo"

git init -q
git config user.name "check-hooks test"
git config user.email "check-hooks-test@example.invalid"
git config commit.gpgsign false
git config core.hooksPath "$repo/.no-hooks"
git config core.autocrlf false
git symbolic-ref HEAD refs/heads/main

commit() { git add -A && git commit -q -m "$1"; }

# Upstream history: U1 on main, and an upstream-only branch with no turtle/ tree.
mkdir -p app
echo "a" > app/A.kt
commit "U1 upstream"
git checkout -q -b up
echo "b" > app/B.kt
commit "U2 upstream"
git checkout -q main

# Turtle's fork point.
mkdir -p turtle
echo "ledger" > turtle/HOOKS.md
echo "x" > turtle/x.kt
commit "T1 turtle"
t1=$(git rev-parse HEAD)

failures=0
# expect <0|1> <base> <name> [text the output must contain]
expect() {
  local want=$1 base=$2 name=$3 needle=${4:-} out status
  set +e
  out=$(bash "$script" "$base" 2>&1)
  status=$?
  set -e
  if [[ "$status" != "$want" ]]; then
    echo "FAIL: $name: exit $status, expected $want"; echo "$out" | sed 's/^/  /'
    failures=$((failures + 1))
  elif [[ -n "$needle" && "$out" != *"$needle"* ]]; then
    echo "FAIL: $name: output lacks '$needle'"; echo "$out" | sed 's/^/  /'
    failures=$((failures + 1))
  else
    echo "ok: $name"
  fi
}
reset() { git reset -q --hard "$t1"; git clean -qfd; }

echo "a2" > app/A.kt
commit "edit upstream"
expect 1 "$t1" "an upstream edit without HOOKS.md fails"
reset

echo "a2" > app/A.kt
echo "ledger 2" > turtle/HOOKS.md
commit "edit upstream with a ledger row"
expect 0 "$t1" "an upstream edit with HOOKS.md passes"
reset

git merge -q --no-ff --no-edit up
expect 0 "$t1" "an upstream merge is skipped" "Upstream merge"
reset

# The sync PR's shape: a rolling branch merges upstream, then main merges that branch.
git checkout -q -b sync
git merge -q --no-ff --no-edit up
git checkout -q main
git merge -q --no-ff --no-edit sync
expect 0 "$t1" "a merged upstream sync branch is skipped" "Upstream merge"
git branch -q -D sync
reset

# A Turtle branch is not an upstream merge: its upstream edit still counts.
git checkout -q -b feature
echo "a4" > app/A.kt
commit "feature edits upstream"
git checkout -q main
git merge -q --no-ff --no-edit feature
expect 1 "$t1" "a merged Turtle branch with an upstream edit fails"
git branch -q -D feature
reset

echo "y" > turtle/y.kt
commit "turtle only"
expect 0 "$t1" "a turtle-only change passes"
reset

echo "a3" > app/A.kt
expect 1 HEAD "an uncommitted upstream edit fails"
reset

# GitHub's community files are Turtle's own and need no ledger change each time their text changes.
mkdir -p .github/ISSUE_TEMPLATE
echo "readme" > README.md
mkdir -p docs
echo "index" > docs/README.md
echo "security" > .github/SECURITY.md
echo "contributing" > .github/CONTRIBUTING.md
echo "funding" > .github/FUNDING.yml
echo "pr" > .github/pull_request_template.md
echo "bug" > .github/ISSUE_TEMPLATE/issue.yml
commit "edit Turtle's community files"
expect 0 "$t1" "Turtle's own community files pass without HOOKS.md"
reset

mkdir -p .github/workflows
echo "ci" > .github/workflows/ci.yml
commit "edit one of upstream's workflows"
expect 1 "$t1" "another .github file without HOOKS.md still fails"
reset

# Upstream files Turtle does not keep are listed in turtle/upstream-removed.txt, and removing one
# again after an upstream merge passes.
mkdir -p fastlane
echo "listing" > fastlane/title.txt
printf '%s
' '# comment' 'fastlane/' > turtle/upstream-removed.txt
commit "upstream's store listing comes back"
listed=$(git rev-parse HEAD)
git rm -r -q fastlane
commit "remove it again"
expect 0 "$listed" "removing a listed upstream path passes without HOOKS.md"
reset

if (( failures > 0 )); then
  echo "$failures check-hooks case(s) failed."
  exit 1
fi
echo "All check-hooks cases passed."
