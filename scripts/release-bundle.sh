#!/usr/bin/env bash
set -euo pipefail

version=$(sed -n 's/^mod_version=//p' gradle.properties)
mod_id=$(sed -n 's/^mod_id=//p' gradle.properties)
minecraft=$(sed -n 's/^minecraft_version=//p' gradle.properties)
version_pattern='(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)'
if ! [[ $version =~ ^$version_pattern$ && $minecraft =~ ^$version_pattern$ && $mod_id =~ ^[a-z][a-z0-9_]{1,63}$ ]]; then
  echo "Set valid mod_id, mod_version and minecraft_version properties." >&2
  exit 1
fi

jar_name="$mod_id-neoforge-$minecraft-$version.jar"
notes=$(awk -v heading="## $version" '$0 == heading { found=1; next } found && /^## / { exit } found' CHANGELOG.md)
if [[ -z ${notes//[[:space:]]/} ]]; then
  echo "Add release notes under the changelog heading '## $version'." >&2
  exit 1
fi

mkdir -p build/release
cp -- "build/libs/$jar_name" build/release/mod.jar
printf '%s\n' "$version" > build/release/version.txt
printf '%s\n' "$jar_name" > build/release/filename.txt
printf '%s\n' "$notes" > build/release/notes.md
(cd build/release && sha256sum mod.jar > sha256.txt)
