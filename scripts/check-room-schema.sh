#!/usr/bin/env bash
# Fails when Room schema history drifts: an uncommitted export, a new version
# that was generated but not committed, or a committed schema file that no
# longer matches the copy on main.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

SCHEMA_DIR="core/database/schemas"
BASE_REF="${SCHEMA_BASE_REF:-origin/main}"

if ! git diff --exit-code -- "$SCHEMA_DIR"; then
    echo "Room schema files differ from HEAD. Commit the exported JSON after a version bump."
    exit 1
fi

untracked="$(git ls-files --others --exclude-standard -- "$SCHEMA_DIR")"
if [ -n "$untracked" ]; then
    echo "Untracked Room schema files (git diff does not see these):"
    echo "$untracked"
    exit 1
fi

if git rev-parse --verify "$BASE_REF" >/dev/null 2>&1; then
    while IFS= read -r file; do
        [ -z "$file" ] && continue
        if [ ! -f "$file" ]; then
            echo "Historical schema $file is missing. Version history is immutable."
            exit 1
        fi
        if ! git diff --exit-code "$BASE_REF" -- "$file"; then
            echo "Historical schema $file changed from $BASE_REF. Never edit a committed schema."
            exit 1
        fi
    done < <(git ls-tree -r --name-only "$BASE_REF" -- "$SCHEMA_DIR")
elif [ "${CI:-}" = "true" ]; then
    echo "Base ref $BASE_REF is not available, so the history of the schemas cannot be checked."
    exit 1
else
    echo "Base ref $BASE_REF is not available; skipped the immutable-history check."
fi
