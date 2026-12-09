#!/usr/bin/env bash
set -euo pipefail

if [[ ${MODRINTH_ENABLED:-false} != true ]]; then
  printf '%s\n' 'Modrinth publication is disabled.'
  exit 0
fi

source "$(dirname -- "${BASH_SOURCE[0]}")/release-artifact.sh"

version=${RELEASE_VERSION:?}
repository=${GITHUB_REPOSITORY:?}
project=${MODRINTH_PROJECT_ID:?}
validate_release_version "$version"
[[ $project =~ ^[A-Za-z0-9]{8}$ ]] || fail "Set MODRINTH_PROJECT_ID to the project's eight-character ID."
[[ -n ${MODRINTH_TOKEN:-} ]] || fail "Set MODRINTH_TOKEN before enabling publication."

umask 077
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
cd "$scratch"
printf 'Authorization: %s\n' "$MODRINTH_TOKEN" > headers
unset MODRINTH_TOKEN

download_release_artifact "$version" "$repository"
digest=$(sha512sum "$file" | cut -d ' ' -f 1)

api=https://api.modrinth.com/v2
user_agent=$repository/$version
version_matches() {
  jq -e --arg project "$project" --arg version "$version" --arg digest "$digest" --arg game "$minecraft" '
    .project_id == $project and .version_number == $version and .status == "listed" and
    .version_type == "release" and .loaders == ["neoforge"] and .game_versions == [$game] and
    .environment == "client_and_server" and any(.files[]; .primary == true and .hashes.sha512 == $digest)
  ' "$1" >/dev/null
}

curl --disable --fail --silent --show-error --proto '=https' --max-time 180 \
  --user-agent "$user_agent" --header @headers "$api/project/$project/version" > versions.json \
  || fail "Cannot list the Modrinth project's versions. Check the project ID and token access."
jq -e --arg version "$version" 'select(type == "array") | [.[] | select(.version_number == $version)]' \
  versions.json > matches.json
if jq -e 'length > 0' matches.json >/dev/null; then
  jq -e 'select(length == 1) | .[0]' matches.json > version.json && version_matches version.json \
    || fail "Modrinth already has a conflicting version for $version."
  printf 'Modrinth already has the released JAR for %s.\n' "$version"
  exit 0
fi

jq -c --arg project "$project" --arg version "$version" --arg game "$minecraft" --arg name "$mod_name" '{
  name: ($name + " " + $version),
  version_number: $version,
  changelog: .body,
  dependencies: [],
  game_versions: [$game],
  version_type: "release",
  status: "listed",
  loaders: ["neoforge"],
  featured: false,
  environment: "client_and_server",
  project_id: $project,
  file_parts: ["jar"],
  primary_file: "jar"
}' release.json > data.json
curl --disable --fail --silent --show-error --proto '=https' --max-time 180 \
  --user-agent "$user_agent" --header @headers --form 'data=<data.json;type=application/json' \
  --form "jar=@$file;type=application/java-archive" "$api/version" > version.json \
  || fail "Cannot upload Modrinth version $version. Check the project and token access."
version_matches version.json || fail "The Modrinth response does not match the released JAR and version metadata."
jq -r '"Published and verified Modrinth version " + .id' version.json
