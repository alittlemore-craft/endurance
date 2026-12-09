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
    jq -n --arg check "$FIXTURE_CASE" '{
      isDraft: ($check == "draft"), isPrerelease: false,
      tagName: "v0.1.0", body: "Verified release notes"
    }'
    ;;
  'api repos/example/endurance/contents/gradle.properties?ref=refs%2Ftags%2Fv0.1.0 --jq .content')
    printf 'tagged metadata\n' >> "$FIXTURE_ROOT/calls"
    version=0.1.0
    if [[ $FIXTURE_CASE == wrong-source ]]; then
      version=0.1.1
    fi
    printf '%s\n' 'mod_id=cinder_glider' 'mod_name=Cinder "Glider"' 'minecraft_version=1.21.1' \
      "mod_version=$version" | base64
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

header=false
metadata=false
file=cinder_glider-neoforge-1.21.1-0.1.0.jar
part=false
method=GET
review=false
while [[ $# -gt 1 ]]; do
  case "$1" in
    --header)
      if [[ $2 == @* && $(cat "${2#@}") == 'Authorization: fixture-token' ]]; then
        header=true
      else
        [[ $2 == 'Content-Type: application/json' ]]
      fi
      shift 2
      ;;
    --request) method=$2; shift 2 ;;
    --data)
      jq -e '. == {status:"processing",requested_status:"approved"}' <<<"$2" >/dev/null
      review=true
      shift 2
      ;;
    --form)
      case "$2" in
        'data=<data.json;type=application/json') metadata=true ;;
        "jar=@$file;type=application/java-archive") part=true ;;
        *) exit 92 ;;
      esac
      shift 2
      ;;
    --proto | --max-time | --user-agent) shift 2 ;;
    --disable | --fail | --silent | --show-error) shift ;;
    *) exit 93 ;;
  esac
done
[[ $header == true ]]
digest=$(sha512sum "$FIXTURE_ROOT/artifact" | cut -d ' ' -f1)
version=$(jq -n --arg digest "$digest" --arg check "$FIXTURE_CASE" '{
  id: "Vers0001",
  project_id: "Proj0001",
  version_number: "0.1.0",
  status: (if $check == "draft-version" then "draft" else "listed" end),
  version_type: "release",
  loaders: (if $check == "wrong-loader" then ["fabric"] else ["neoforge"] end),
  game_versions: ["1.21.1"],
  environment: "client_and_server",
  files: [{primary: true, hashes: {
    sha512: (if $check == "conflict" or $check == "wrong-response" then "different" else $digest end)
  }}]
}')

case "$1" in
  https://api.modrinth.com/v2/project/Proj0001)
    [[ $metadata == false && $part == false ]]
    if [[ $method == PATCH ]]; then
      [[ $review == true ]]
      printf 'Modrinth submit for review\n' >> "$FIXTURE_ROOT/calls"
      [[ $FIXTURE_CASE != review-rejected ]] || exit 22
      touch "$FIXTURE_ROOT/submitted"
    else
      [[ $method == GET && $review == false ]]
      printf 'Modrinth project\n' >> "$FIXTURE_ROOT/calls"
      status=approved
      case "$FIXTURE_CASE" in
        new-draft | existing-draft | review-rejected | review-unconfirmed) status=draft ;;
        processing) status=processing ;;
        rejected-project) status=rejected ;;
      esac
      if [[ -e $FIXTURE_ROOT/submitted && $FIXTURE_CASE != review-unconfirmed ]]; then
        status=processing
      fi
      title='Cinder "Glider"'
      [[ $FIXTURE_CASE != wrong-project ]] || title='Another Project'
      jq -n --arg status "$status" --arg title "$title" '{id:"Proj0001",title:$title,status:$status}'
    fi
    ;;
  https://api.modrinth.com/v2/project/Proj0001/version)
    [[ $metadata == false && $part == false ]]
    printf 'Modrinth versions\n' >> "$FIXTURE_ROOT/calls"
    case "$FIXTURE_CASE" in
      existing | existing-draft | conflict | wrong-loader | draft-version) jq '[.]' <<< "$version" ;;
      *) printf '[]\n' ;;
    esac
    ;;
  https://api.modrinth.com/v2/version)
    [[ $metadata == true && $part == true ]]
    printf 'Modrinth upload\n' >> "$FIXTURE_ROOT/calls"
    cmp "$file" "$FIXTURE_ROOT/artifact"
    jq -e '. == {
      name: "Cinder \"Glider\" 0.1.0",
      version_number: "0.1.0",
      changelog: "Verified release notes",
      dependencies: [],
      game_versions: ["1.21.1"],
      version_type: "release",
      status: "listed",
      loaders: ["neoforge"],
      featured: false,
      environment: "client_and_server",
      project_id: "Proj0001",
      file_parts: ["jar"],
      primary_file: "jar"
    }' data.json >/dev/null
    if [[ $FIXTURE_CASE == upload-rejected ]]; then
      exit 22
    fi
    printf '%s\n' "$version"
    ;;
  *) exit 94 ;;
esac
EOF
chmod +x "$scratch/bin/gh" "$scratch/bin/curl"

publisher="$script_dir/release-modrinth.sh"
env -u RELEASE_VERSION -u GITHUB_REPOSITORY -u GH_TOKEN -u MODRINTH_PROJECT_ID -u MODRINTH_TOKEN \
  MODRINTH_ENABLED=false bash "$publisher"
[[ ! -e "$scratch/calls" ]]

export MODRINTH_ENABLED=true RELEASE_VERSION=0.1.0 GITHUB_REPOSITORY=example/endurance
export GH_TOKEN=fixture-github-token MODRINTH_PROJECT_ID=Proj0001
if env -u MODRINTH_TOKEN bash "$publisher" > "$scratch/output" 2>&1; then
  printf '%s\n' 'The enabled Modrinth release accepted a missing token.' >&2
  exit 1
fi
[[ ! -e "$scratch/calls" ]]
grep -q 'Set MODRINTH_TOKEN' "$scratch/output"
export MODRINTH_TOKEN=fixture-token

check() {
  local scenario=$1 status=$2 expected_calls=$3 actual_status
  : > "$scratch/calls"
  rm -f -- "$scratch/submitted"
  if FIXTURE_CASE=$scenario bash "$publisher" > "$scratch/output" 2>&1; then
    actual_status=0
  else
    actual_status=$?
  fi
  if [[ $actual_status != "$status" || $(cat "$scratch/calls") != "$expected_calls" ]]; then
    printf 'Modrinth release check failed for %s (exit %s, expected %s).\n' \
      "$scenario" "$actual_status" "$status" >&2
    cat "$scratch/output" "$scratch/calls" >&2
    exit 1
  fi
}

metadata_read=$'release view\ntagged metadata'
release_download=$metadata_read$'\nrelease download'
project_read=$release_download$'\nModrinth project'
list_versions=$project_read$'\nModrinth versions'
upload_version=$list_versions$'\nModrinth upload'
review_project=$'\nModrinth submit for review\nModrinth project'
check new 0 "$upload_version"
check existing 0 "$list_versions"
check new-draft 0 "$upload_version$review_project"
check existing-draft 0 "$list_versions$review_project"
check processing 0 "$upload_version"
check rejected-project 1 "$project_read"
check wrong-project 1 "$project_read"
check review-rejected 1 "$upload_version"$'\nModrinth submit for review'
check review-unconfirmed 1 "$upload_version$review_project"
check conflict 1 "$list_versions"
check wrong-loader 1 "$list_versions"
check draft-version 1 "$list_versions"
check upload-rejected 1 "$upload_version"
grep -Fx 'Cannot upload Modrinth version 0.1.0. Check the project and token access.' "$scratch/output" >/dev/null
check wrong-response 1 "$upload_version"
check checksum 1 "$release_download"
check draft 1 'release view'
check wrong-source 1 "$metadata_read"
printf '%s\n' 'Modrinth promotion checks passed.'
