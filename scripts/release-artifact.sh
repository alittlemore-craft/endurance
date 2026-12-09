#!/usr/bin/env bash

fail() {
  printf '%s\n' "$1" >&2
  exit 1
}

validate_release_version() {
  [[ $1 =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]] || fail "Invalid release version."
}

download_release_artifact() {
  local version=$1 repository=$2
  local tag=v$version properties mod_id

  gh release view "$tag" --repo "$repository" --json isDraft,isPrerelease,tagName,body > release.json
  jq -e --arg tag "$tag" '.tagName == $tag and .isDraft == false and .isPrerelease == false' release.json >/dev/null \
    || fail "Choose a published GitHub release for $tag."
  properties=$(gh api "repos/$repository/contents/gradle.properties?ref=refs%2Ftags%2F$tag" --jq '.content' | base64 --decode)
  mod_id=$(sed -n 's/^mod_id=//p' <<< "$properties")
  mod_name=$(sed -n 's/^mod_name=//p' <<< "$properties")
  minecraft=$(sed -n 's/^minecraft_version=//p' <<< "$properties")
  neo_version=$(sed -n 's/^neo_version=//p' <<< "$properties")
  [[ $(sed -n 's/^mod_version=//p' <<< "$properties") == "$version" &&
    $mod_id =~ ^[a-z][a-z0-9_]{1,63}$ && -n $mod_name && $minecraft =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] \
    || fail "The released gradle.properties does not identify the expected mod and version."
  file=$mod_id-neoforge-$minecraft-$version.jar
  gh release download "$tag" --repo "$repository" --pattern "$file" --pattern "$file.sha256"
  [[ -s $file && $(sha256sum "$file") == "$(cat "$file.sha256")" ]] \
    || fail "The GitHub release JAR does not match its SHA-256 file."
}
