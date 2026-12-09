#!/usr/bin/env bash
set -euo pipefail

if [[ ${CURSEFORGE_ENABLED:-false} != true ]]; then
  printf '%s\n' 'CurseForge publication is disabled.'
  exit 0
fi

source "$(dirname -- "${BASH_SOURCE[0]}")/release-artifact.sh"

version=${RELEASE_VERSION:?}
repository=${GITHUB_REPOSITORY:?}
project=${CURSEFORGE_PROJECT_ID:-}
validate_release_version "$version"
[[ $project =~ ^[1-9][0-9]*$ ]] || fail "Set CURSEFORGE_PROJECT_ID to the project's positive numeric ID."
[[ -n ${CURSEFORGE_TOKEN:-} && $CURSEFORGE_TOKEN != *$'\r'* && $CURSEFORGE_TOKEN != *$'\n'* ]] \
  || fail "Set CURSEFORGE_TOKEN to a single-line author API token before enabling publication."

umask 077
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
cd "$scratch"
printf 'X-Api-Token: %s\n' "$CURSEFORGE_TOKEN" > headers
unset CURSEFORGE_TOKEN

download_release_artifact "$version" "$repository"
[[ $neo_version =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[A-Za-z0-9.-]+)?$ ]] \
  || fail "The released gradle.properties does not identify a NeoForge version."

jq -ce --arg version "$version" --arg name "$mod_name" --arg game "$minecraft" '
  select(.body | type == "string" and test("\\S")) | {
    displayName: ($name + " " + $version),
    changelog: .body,
    changelogType: "markdown",
    gameVersionNames: [$game, "NeoForge", "Client", "Server"],
    releaseType: "release",
    isMarkedForManualRelease: false
  }' release.json > metadata.json || fail "GitHub release notes are required for the CurseForge changelog."

curl --disable --fail --silent --show-error --proto '=https' --max-time 180 \
  --user-agent "$repository/$version" --header @headers --form 'metadata=<metadata.json;type=application/json' \
  --form "file=@$file;type=application/java-archive" "https://minecraft.curseforge.com/api/projects/$project/upload-file" \
  > response.json || fail "Cannot confirm CurseForge upload. Check the CurseForge Author Dashboard before uploading again."
file_id=$(jq -ser 'select(length == 1) | .[0].id | select(type == "number" and . > 0 and . == floor)' response.json 2>/dev/null) \
  || fail "CurseForge returned no valid file ID. Check the CurseForge Author Dashboard before uploading again."
printf 'Submitted CurseForge file %s for automatic release after moderation.\n' "$file_id"
