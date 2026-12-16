#!/bin/sh
# Release train helper: bump version, commit, tag, push. CI builds & publishes.
# Usage: scripts/release.sh 1.2.0
#
# This push is the documented release-train exception to the PR-only rule
# in AGENTS.md: day-to-day changes land via PR, but cutting a release tags
# the already-merged main directly. The owner runs this interactively;
# agents must not run it (agent pushes go through the local build-verifier
# gate first, then remote review on the PR; see docs/REVIEW.md for review flow).
set -e
VERSION="$1"
if [ -z "$VERSION" ]; then echo "Usage: $0 <version>"; exit 1; fi
if [ -n "$(git status --porcelain)" ]; then echo "Working tree is dirty — commit or stash first."; exit 1; fi
if [ "$(git branch --show-current)" != "main" ]; then echo "Releases are cut from main."; exit 1; fi
if git rev-parse -q --verify "refs/tags/v$VERSION" >/dev/null; then echo "Tag v$VERSION already exists."; exit 1; fi
CODE=$(grep -oE 'versionCode = [0-9]+' app/build.gradle.kts | head -1 | grep -oE '[0-9]+')
NEWCODE=$((CODE + 1))
sed -i.bak -E "s/versionCode = [0-9]+/versionCode = $NEWCODE/" app/build.gradle.kts
sed -i.bak -E "s/versionName = \"[^\"]+\"/versionName = \"$VERSION\"/" app/build.gradle.kts
rm -f app/build.gradle.kts.bak
git add app/build.gradle.kts
git commit -m "chore(release): bump version to $VERSION (code $NEWCODE)"
git tag "v$VERSION"
git push origin main "v$VERSION"
echo "Pushed v$VERSION - CI will build & publish release."
