#!/usr/bin/env bash
set -euo pipefail

script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT

export FIXTURE_ROOT=$scratch
export PATH="$scratch/bin:$PATH"
mkdir "$scratch/bin"
printf '%s\n' 'checked GitHub artifact' > "$scratch/artifact"

cat > "$scratch/bin/gh" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail

file=cinder_glider-neoforge-1.21.1-0.1.0.jar
case "$*" in
  'release view v0.1.0 --repo example/endurance --json isDraft,isPrerelease,tagName,body')
    printf 'release view\n' >> "$FIXTURE_ROOT/calls"
    jq -n --arg scenario "$FIXTURE_CASE" '{
      isDraft: ($scenario == "draft"), isPrerelease: ($scenario == "prerelease"),
      tagName: "v0.1.0",
      body: (if $scenario == "missing-changelog" then "" else "Verified release notes\n\n- Exact Markdown" end)
    }'
    ;;
  'api repos/example/endurance/contents/gradle.properties?ref=refs%2Ftags%2Fv0.1.0 --jq .content')
    printf 'tagged metadata\n' >> "$FIXTURE_ROOT/calls"
    version=0.1.0
    if [[ $FIXTURE_CASE == wrong-source ]]; then
      version=0.1.1
    fi
    {
      printf '%s\n' 'mod_id=cinder_glider' 'mod_name=Cinder "Glider"' 'minecraft_version=1.21.1' "mod_version=$version"
      if [[ $FIXTURE_CASE != no-neoforge ]]; then
        printf '%s\n' 'neo_version=21.1.248'
      fi
    } | base64
    ;;
  "release download v0.1.0 --repo example/endurance --pattern $file --pattern $file.sha256")
    printf 'release download\n' >> "$FIXTURE_ROOT/calls"
    cp "$FIXTURE_ROOT/artifact" "$file"
    sha256sum "$file" > "$file.sha256"
    if [[ $FIXTURE_CASE == checksum ]]; then
      printf '%s\n' 'unexpected GitHub asset bytes' >> "$file"
    fi
    ;;
  *) exit 91 ;;
esac
EOF

cat > "$scratch/bin/curl" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail

printf 'CurseForge upload\n' >> "$FIXTURE_ROOT/calls"
file=cinder_glider-neoforge-1.21.1-0.1.0.jar
[[ "$#" == 17 &&
   $1 == --disable && $2 == --fail && $3 == --silent && $4 == --show-error &&
   $5 == --proto && $6 == '=https' && $7 == --max-time && $8 == 180 &&
   $9 == --user-agent && ${10} == example/endurance/0.1.0 &&
   ${11} == --header && ${12} == '@headers' &&
   ${13} == --form && ${14} == 'metadata=<metadata.json;type=application/json' &&
   ${15} == --form && ${16} == "file=@$file;type=application/java-archive" &&
   ${17} == https://minecraft.curseforge.com/api/projects/12345/upload-file ]] ||
  exit 92
[[ $(cat headers) == 'X-Api-Token: fixture-token' && $(stat -c %a headers) == 600 &&
   -z ${CURSEFORGE_TOKEN+x} ]]
cmp "$file" "$FIXTURE_ROOT/artifact"
jq -e '. == {
  displayName: "Cinder \"Glider\" 0.1.0",
  changelog: "Verified release notes\n\n- Exact Markdown",
  changelogType: "markdown",
  gameVersionNames: ["1.21.1", "NeoForge", "Client", "Server"],
  releaseType: "release",
  isMarkedForManualRelease: false
}' metadata.json >/dev/null

case "$FIXTURE_CASE" in
  upload-rejected) exit 22 ;;
  upload-timeout) exit 28 ;;
  invalid-id) printf '{"id":"7890"}\n' ;;
  malformed-response) printf 'unexpected response\n' ;;
  *) printf '{"id":7890}\n' ;;
esac
EOF
chmod +x "$scratch/bin/gh" "$scratch/bin/curl"

publisher="$script_dir/release-curseforge.sh"
env -u RELEASE_VERSION -u GITHUB_REPOSITORY -u GH_TOKEN -u CURSEFORGE_PROJECT_ID -u CURSEFORGE_TOKEN \
  CURSEFORGE_ENABLED=false bash "$publisher"
[[ ! -e "$scratch/calls" ]]

export CURSEFORGE_ENABLED=true RELEASE_VERSION=0.1.0 GITHUB_REPOSITORY=example/endurance
export GH_TOKEN=fixture-github-token CURSEFORGE_PROJECT_ID=12345 CURSEFORGE_TOKEN=fixture-token

check() {
  local scenario=$1 status=$2 expected_calls=$3 expected_message=$4 actual_status
  shift 4
  : > "$scratch/calls"
  if FIXTURE_CASE=$scenario env "$@" bash "$publisher" > "$scratch/output" 2>&1; then
    actual_status=0
  else
    actual_status=$?
  fi
  if [[ $actual_status != "$status" || $(cat "$scratch/calls") != "$expected_calls" ]] ||
    ! grep -Fq -- "$expected_message" "$scratch/output" ||
    grep -Fq 'fixture-token' "$scratch/output"; then
    printf 'CurseForge release check failed for %s (exit %s, expected %s).\n' \
      "$scenario" "$actual_status" "$status" >&2
    cat "$scratch/output" "$scratch/calls" >&2
    exit 1
  fi
}

metadata_read=$'release view\ntagged metadata'
release_download=$metadata_read$'\nrelease download'
upload_version=$release_download$'\nCurseForge upload'

check missing-project 1 '' 'Set CURSEFORGE_PROJECT_ID' -u CURSEFORGE_PROJECT_ID
check invalid-project 1 '' 'Set CURSEFORGE_PROJECT_ID' CURSEFORGE_PROJECT_ID=0
check nonnumeric-project 1 '' 'Set CURSEFORGE_PROJECT_ID' CURSEFORGE_PROJECT_ID=1/2
check missing-token 1 '' 'Set CURSEFORGE_TOKEN' -u CURSEFORGE_TOKEN
check multiline-token 1 '' 'Set CURSEFORGE_TOKEN' CURSEFORGE_TOKEN=$'token\nX-Bad: header'
check invalid-version 1 '' 'Invalid release version.' RELEASE_VERSION=v0.1.0
check draft 1 'release view' 'Choose a published GitHub release'
check prerelease 1 'release view' 'Choose a published GitHub release'
check wrong-source 1 "$metadata_read" 'does not identify the expected mod and version'
check checksum 1 "$release_download" 'does not match its SHA-256'
check no-neoforge 1 "$release_download" 'does not identify a NeoForge version'
check missing-changelog 1 "$release_download" 'GitHub release notes are required'
check new 0 "$upload_version" 'Submitted CurseForge file 7890 for automatic release after moderation.'
check upload-rejected 1 "$upload_version" 'Check the CurseForge Author Dashboard before uploading again.'
check upload-timeout 1 "$upload_version" 'Check the CurseForge Author Dashboard before uploading again.'
check invalid-id 1 "$upload_version" 'Check the CurseForge Author Dashboard before uploading again.'
check malformed-response 1 "$upload_version" 'Check the CurseForge Author Dashboard before uploading again.'
printf '%s\n' 'CurseForge promotion checks passed.'
