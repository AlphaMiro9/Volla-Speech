#!/usr/bin/env bash
# Merges a commit of main into the local branch `voila`, which holds main of the Voila-Speech repository (created if
# missing). Fetching and pushing that branch is up to the caller, see .github/workflows/voila.yml.
#
#   scripts/voila/sync.sh [<commit of main>]
#
# A plain merge would conflict on every renamed line. Instead both sides of main's change (last merged state and new
# state) are renamed first, and the difference between them is merged. Voilà's own commits therefore survive, and only
# real overlaps conflict (exit code 1, nothing is changed then).
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

source=$(git rev-parse --verify "${1:-HEAD}^{commit}")
tmp=$(mktemp -d)
trap 'git worktree remove --force "$tmp/tree" 2>/dev/null || true; rm -rf "$tmp"' EXIT

# Prints a commit holding the renamed tree of commit $1, using the rename script of that same commit.
renamed() {
  git worktree add -q --detach "$tmp/tree" "$1"
  (cd "$tmp/tree" && bash scripts/voila/rename.sh && git add -A) >&2
  local tree
  tree=$(git -C "$tmp/tree" write-tree)
  git worktree remove --force "$tmp/tree"
  git commit-tree "$tree" -m "Renamed $1"
}

subject=$(git log -1 --format=%s "$source")
new=$(renamed "$source")
if old=$(git rev-parse -q --verify refs/heads/voila); then
  if git merge-base --is-ancestor "$source" "$old"; then
    echo "voila already contains $source"
    exit 0
  fi
  base=$(renamed "$(git merge-base "$old" "$source")")
  if ! result=$(git merge-tree --write-tree --merge-base="$base" "$old" "$new"); then
    printf '%s\n' "$result" >&2
    echo "::error::main and voila changed the same lines; merge by hand (see CLAUDE.md)" >&2
    exit 1
  fi
  commit=$(git commit-tree "$result" -p "$old" -p "$source" -m "Merge main: $subject")
else
  commit=$(git commit-tree "$new^{tree}" -p "$source" -m "Voilà Speech: fork of Volla Speech")
fi
git update-ref refs/heads/voila "$commit"
echo "voila is now $commit"
