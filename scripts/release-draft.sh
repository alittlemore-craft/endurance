#!/usr/bin/env bash
set -euo pipefail

fail() {
  printf '%s\n' "$1" >&2
  exit 1
}

repo=${GITHUB_REPOSITORY:?}
run_id=${SOURCE_RUN_ID:?}
version=${RELEASE_VERSION:?}
version_pattern='(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)'
[[ $run_id =~ ^[1-9][0-9]*$ && $version =~ ^$version_pattern$ ]] || fail "Invalid run ID or version."

run=$(gh api "repos/$repo/actions/runs/$run_id")
jq -e --arg repo "$repo" '
  .path == ".github/workflows/ci.yml" and .event == "push" and
  .head_branch == "main" and .head_repository.full_name == $repo and
  .conclusion == "success"
' <<<"$run" >/dev/null || fail "Select a successful Verify mod push to this repository's main branch."
commit=$(jq -r '.head_sha' <<<"$run")
attempt=$(jq -r '.run_attempt' <<<"$run")
[[ $commit =~ ^[0-9a-f]{40}$ && $attempt =~ ^[1-9][0-9]*$ ]] || fail "Invalid run metadata."
relation=$(gh api "repos/$repo/compare/$commit...main" --jq '.status')
[[ $relation == identical || $relation == ahead ]] || fail "The checked commit is outside main history."
source_properties=$(gh api "repos/$repo/contents/gradle.properties?ref=$commit" --jq '.content' | base64 --decode)
[[ $(sed -n 's/^mod_version=//p' <<<"$source_properties") == "$version" ]] || fail "The version at the checked commit does not match."

scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
gh run download "$run_id" --repo "$repo" --name "release-$run_id-$attempt" --dir "$scratch"
cd "$scratch"
[[ $(cat version.txt) == "$version" && -s notes.md ]] || fail "The checked version or release notes do not match."
filename=$(cat filename.txt)
[[ $filename =~ ^[a-z][a-z0-9_.-]*\.jar$ && $filename == *-"$version.jar" ]] || fail "Invalid artifact name."
[[ $(sha256sum mod.jar) == "$(cat sha256.txt)" ]] || fail "The checked JAR digest does not match."
mv -- mod.jar "$filename"
sha256sum "$filename" > "$filename.sha256"

tag="v$version"
tags=$(gh api --paginate "repos/$repo/releases" --jq '.[].tag_name')
if grep -Fxq "$tag" <<<"$tags"; then
  fail "A release or draft already exists for $tag."
fi
latest=$(grep -E "^v$version_pattern$" <<<"$tags" | sort -V | tail -n 1 || true)
if [[ -n $latest && $(printf '%s\n' "$latest" "$tag" | sort -V | tail -n 1) != "$tag" ]]; then
  fail "Version $version must be newer than the existing releases."
fi
existing_ref=$(gh api "repos/$repo/git/matching-refs/tags/$tag" \
  --jq ".[] | select(.ref == \"refs/tags/$tag\") | .ref")
[[ -z $existing_ref ]] || fail "Tag $tag already exists."

gh release create "$tag" "$filename" "$filename.sha256" --repo "$repo" \
  --target "$commit" --title "$version" --notes-file notes.md --draft
