#!/usr/bin/env bash
# Removes the upstream files Turtle does not keep (turtle/upstream-removed.txt), and keeps Turtle's
# own copy of the files it has replaced. Run it from the repository root:
#
#   - in the middle of an upstream merge that stopped on conflicts: it settles every conflict that
#     is only about these files, and tells you whether any real ones are left;
#   - after a merge that went through: it removes what upstream added back, ready to commit.
#
# It stages its changes and commits nothing.
set -euo pipefail
list=turtle/upstream-removed.txt
# Files that exist upstream too but whose content is Turtle's own. Ours always wins.
ours=(README.md docs/README.md .github/FUNDING.yml .github/pull_request_template.md .github/ISSUE_TEMPLATE)

removed=0
drop() {
  if [[ -n "$(git ls-files -- "$1")" ]]; then
    git rm -r -q -f --ignore-unmatch -- "$1"
    removed=$((removed + 1))
  fi
  # A file upstream changed and we deleted is left in the working tree by the merge.
  rm -rf -- "$1"
}

paths=()
while IFS= read -r path || [[ -n "$path" ]]; do
  path="${path%[[:cntrl:]]}"   # a checkout with Windows line endings
  [[ -z "$path" || "${path:0:1}" == "#" ]] && continue
  paths+=("$path")
done < "$list"
for path in "${paths[@]}"; do drop "$path"; done

# A new workflow of upstream's is not on the list yet: add it, so the list stays complete and nothing
# of upstream's starts running here.
for wf in $(git ls-files .github/workflows | grep -v '/turtle-' | sort -u || true); do
  echo "$wf" >> "$list"
  drop "$wf"
  echo "New upstream workflow removed and added to $list: $wf"
done
git add "$list"

# Our side of the merge: HEAD while a merge is stopped, its first parent once it went through.
mine=""
if git rev-parse -q --verify MERGE_HEAD > /dev/null; then
  mine=HEAD
elif git rev-parse -q --verify "HEAD^2" > /dev/null; then
  mine="HEAD^1"
fi
if [[ -n "$mine" ]]; then
  for path in "${ours[@]}"; do
    # Nothing to do when the merge left it as we had it. Local edits made after a finished merge are
    # not thrown away: say so and leave the file alone.
    if [[ -z "$(git diff --name-only "$mine" -- "$path")" && -z "$(git ls-files -u -- "$path")" ]]; then continue; fi
    if [[ "$mine" != HEAD && -n "$(git diff --name-only HEAD -- "$path")" ]]; then
      echo "Left alone, it has changes that are not committed: $path"
      continue
    fi
    git rm -r -q -f --ignore-unmatch -- "$path"
    rm -rf -- "$path"
    if git cat-file -e "$mine:$path" 2> /dev/null; then git checkout -q "$mine" -- "$path"; fi
    echo "Kept Turtle's own: $path"
  done
fi

left=$(git diff --name-only --diff-filter=U)
echo "Removed $removed path(s) Turtle does not keep."
if [[ -n "$left" ]]; then
  echo "Conflicts left to settle by hand:"
  echo "$left"
  exit 1
fi
echo "No conflicts left."
