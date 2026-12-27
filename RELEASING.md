# Release a mod

Keep the version in `gradle.properties`. Use plain `MAJOR.MINOR.PATCH` and update
the matching `## X.Y.Z` sections in `CHANGELOG.md` and `CHANGELOG.ru.md` together.
Keep their facts and player instructions equivalent. Use patches for ordinary releases
within the current milestone, minors for project milestones and majors for a
new compatibility generation. Document breaking API, save and network changes
explicitly, along with Minecraft and loader compatibility. Keep the mod ID and
persistent registry IDs stable.

1. Test the release JAR in a clean profile with the declared dependencies.
   For a shared-side mod, also test it on a dedicated server.
2. Integrate the version and changelog into `main`. Put the version in the
   release PR title and final integration commit. Wait for **Verify mod**.
   Only a successful main push supplies an artifact for promotion.
3. Dispatch **Prepare release draft** from `main` with the checked run ID and
   expected version. The workflow verifies provenance, the version and the JAR
   hash. It creates a GitHub draft whose tag targets the checked commit.
4. Review the tag target, notes and checksum asset, then publish the draft.
   Enable immutable releases in repository settings before publishing.
5. Verify the GitHub JAR against its checksum before updating a pack pin.
   After Modrinth setup and owner approval, dispatch **Publish released mod to
   Modrinth** from main with the published version. The job downloads the
   published GitHub JAR and checks its hash before and after upload.
6. After CurseForge setup and owner approval, dispatch **Submit released mod
   to CurseForge** with the same published GitHub release version.

Protect the GitHub Actions `release` environment so only the main branch can use
it. The draft workflow uses the scoped GitHub Actions token.

## Optional release screenshot

Choose one README screenshot that shows a change in this version. For motion,
record the action and its result in a short clip for the gallery. Link the
scene from the English and Russian [illustrated changelog](https://alittlemore-craft.github.io/docs/en/mods/endurance/changelog/).

To show the screenshot above the GitHub notes, add
`publishing/release-covers/<mod_version>.txt` with the exact version from
`gradle.properties`. Give the filename in `media/` and plain English alt text
on one line. For example, see [0.6.0](publishing/release-covers/0.6.0.txt).

Run `make release-bundle` after building the JAR. Check the screenshot and
version link in `build/release/notes.md` and in the draft. The image URL
uses the checked commit. Without a matching file the bundle keeps the
original changelog text alone. Modrinth and CurseForge use the published
GitHub notes.

## Modrinth setup

Set `PUBLISH` to `false` in the `modrinth` environment during setup.
Prepare the draft project under the organization. Take the title and summary
from `mod_name` and `mod_description` in `gradle.properties`. Use the README as
the description. Check that the icon meets the
[Modrinth artwork rules](https://modrinth.com/legal/rules#generative-ai).
Verify the public links and complete all applicable
[content disclosures](https://support.modrinth.com/en/articles/16567675-content-disclosures).
The draft needs a version before it can be submitted for moderation.

After the owner authorizes the first upload, restrict deployments to
`main` in the GitHub Actions `modrinth` environment. Set these values in
that environment.

- Variable `MODRINTH_PROJECT_ID` contains the project's eight-character ID.
- Secret `MODRINTH_TOKEN` contains a Modrinth personal access token belonging
  to a member who can upload versions and submit the project for review. Give it
  `PROJECT_READ`, `PROJECT_WRITE`, `VERSION_READ` and `VERSION_CREATE`.

Set `PUBLISH` to `true` in the `modrinth` environment and dispatch the workflow
with the published GitHub release version. An unset switch disables publication.

The workflow uses [Modrinth API v2](https://api.modrinth.com/docs?api=v2).
It verifies the released GitHub JAR's SHA-256 and checks the primary file's
SHA-512 in the version response. The uploaded version is listed and supports
both client and server. The workflow submits a draft project for public release
after moderation. Complete the listing and disclosures before dispatching.
A repeat dispatch accepts the same listed version and file and rejects
a conflicting or draft version. GitHub publication runs independently.

## CurseForge setup

Set `PUBLISH` to `false` in the `curseforge` environment during setup. In the
[CurseForge Author Dashboard](https://authors.curseforge.com/), create a
Minecraft project in the Mods class. Use the title and summary from
`gradle.properties` and the README as the English description. Use the same
[06 Summit PNG](publishing/modrinth/icon.png) for this listing. Select the
GPL-3.0-or-later license and link to
the public source and issue tracker when available. Follow the
[project submission guide](https://support.curseforge.com/support/solutions/articles/9000199552-project-submission-guide-and-tips).

Protect the GitHub Actions `curseforge` environment so only `main` can use it.
Set the environment variable `CURSEFORGE_PROJECT_ID` to the numeric project
ID. Set the environment secret `CURSEFORGE_TOKEN` to an
[author API token](https://authors.curseforge.com/#/tokens) from a member allowed
to upload files. Keep the token in GitHub Actions secrets.

After owner approval, set `PUBLISH` to `true` in the `curseforge` environment.
An unset switch disables publication. Confirm in the dashboard's Files tab that
the version is absent, including files awaiting moderation. Dispatch **Submit
released mod to CurseForge** from `main` with the published GitHub release version.

The job uses the [CurseForge Upload API](https://support.curseforge.com/support/solutions/articles/9000197321-curseforge-upload-api).
It verifies the released JAR against the GitHub SHA-256 and uploads it with the
GitHub release notes for automatic release after moderation. The API returns
the CurseForge file ID. Check that file for the expected Minecraft version,
NeoForge and both environments. Once public, download it and compare its
SHA-256 with the GitHub checksum before updating a pack pin.

If the request fails or the response lacks a file ID, look for the file in
the dashboard before dispatching again. Uploads can reach CurseForge even
when Actions receives no confirmation.

## Verify locally

Run `make verify` with Java 21. On Windows, run `gradlew.bat check jar` for the
Java and JAR checks. Run `make verify-modrinth verify-curseforge` with Bash
and jq to exercise both promotion scripts against local fixtures. The built
JAR is in `build/libs/`.

## Recovery

If a checked artifact expires, run verification again on an eligible main
push. If a draft upload is interrupted, inspect the existing draft and recover
from the same retained artifact. Publish a new version for any change to a
published file. If a future release supports multiple targets, include the
loader and Minecraft version in each JAR filename and verify every target.
