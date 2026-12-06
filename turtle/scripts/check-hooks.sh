#!/usr/bin/env bash
# Fails when a change edits upstream (non-turtle) paths without updating turtle/HOOKS.md.
# Usage: check-hooks.sh <base-ref>   (e.g. origin/main; HEAD for uncommitted work)
# Upstream merges are skipped by content, not branch name (as in turtle-release.yml, where upstream
# tags have no branding.properties): commits with no turtle/ tree are upstream's own, and a merge
# whose second parent has no turtle/ tree brings them in. Self-test: turtle/scripts/test-check-hooks.sh.
set -euo pipefail
base="${1:-origin/main}"
merge_base=$(git merge-base "$base" HEAD)
# Files each Turtle commit since the base changed, plus uncommitted and untracked files when run on a
# working tree (`check-hooks.sh HEAD` checks only what is not committed yet). CI checkouts have none
# of the latter.
commit_files() {
  local c parents
  for c in $(git rev-list "$merge_base"..HEAD); do
    git cat-file -e "$c:turtle" 2>/dev/null || continue
    read -r -a parents <<< "$(git rev-list --parents -n1 "$c")"
    if (( ${#parents[@]} > 2 )); then
      if ! git cat-file -e "${parents[2]}:turtle" 2>/dev/null; then
        echo "Upstream merge $c skipped." >&2
        continue
      fi
      # Any other merge: only what it resolved itself. Its branch's commits are listed on their own.
      git diff-tree -c --no-commit-id --name-only -r "$c"
    else
      git diff-tree --no-commit-id --name-only -r --root "$c"
    fi
  done
}
changed=$({ commit_files; git diff --name-only HEAD; git ls-files --others --exclude-standard; } | sort -u)
# What GitHub shows around the code is Turtle's own (HOOKS.md, "GitHub's community files"): the
# README, the index of docs/, the security policy and contributing guide in .github/, the funding
# file, and the issue and pull request templates. Editing them needs no ledger change.
upstream_changes=$(echo "$changed" | grep -vE '^(turtle/|\.github/workflows/turtle-|(docs/)?README[.]md$|[.]github/(SECURITY|CONTRIBUTING)[.]md$|[.]github/(FUNDING[.]yml|pull_request_template[.]md)$|[.]github/ISSUE_TEMPLATE/|$)' || true)
# Upstream files Turtle does not keep (turtle/upstream-removed.txt): removing one again after an
# upstream merge needs no ledger change either.
if [[ -f turtle/upstream-removed.txt ]]; then
  upstream_changes=$(echo "$upstream_changes" | awk 'NR == FNR { sub(/[[:cntrl:]]+$/, ""); if ($0 != "" && substr($0, 1, 1) != "#") gone[$0]; next } { for (p in gone) if (index($0, p) == 1) next; print }' turtle/upstream-removed.txt - || true)
fi
if [[ -z "$upstream_changes" ]]; then
  echo "No upstream files changed."
  exit 0
fi
if echo "$changed" | grep -qx 'turtle/HOOKS.md'; then
  echo "Upstream files changed and turtle/HOOKS.md updated:"
  echo "$upstream_changes"
  exit 0
fi
echo "::error::These upstream files changed but turtle/HOOKS.md was not updated:"
echo "$upstream_changes"
exit 1
