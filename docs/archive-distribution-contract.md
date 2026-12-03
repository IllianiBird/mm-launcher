# Portable archive distribution contract

## Native installer CI

The generic archive described below remains a developer-only prototype;
CI does not build, verify or upload it. CI builds five native
installer/checksum pairs, each on its target host:
`MegaMek-Launcher-<version>-windows-x64.msi`,
`MegaMek-Launcher-<version>-linux-x64.deb`,
`MegaMek-Launcher-<version>-linux-x64.rpm`, and
`MegaMek-Launcher-<version>-macos-{intel,apple-silicon}.pkg`.
The Linux job also builds and runs `verifyPortableArchive` on
`MegaMek-Launcher-<version>-linux-x64-portable.tar.gz`, the Java-bundled host-native archive
for distributions the `.deb`/`.rpm` packages and self-update do not serve. It is a release
asset alongside the installers but is never self-updated: released portable copies only
offer to open the newer release's page. A separate job builds
`MegaMek-Launcher-<version>-linux-x64.flatpak` from that archive; it is also a release asset that only
offers to open the newer release's page.
Each has an exact-name `.sha256` counterpart. MSI uses jpackage's
full-module runtime and WiX 3.14; Linux and macOS use a host-native
`ALL-MODULE-PATH` jlink image passed to jpackage via `--runtime-image`.
These images retain `bin/java` for games, `lib/modules`, and upstream
`legal/` notices. CI only inspects installer contents and checksums;
the native-installer workflow never installs them or publishes a release. A separate manual
release workflow reuses that complete build/test workflow before publication. Optional Windows MSI
signing and separate Apple signing/notarization are prepared but disabled by default;
account setup and live verification remain pending. Linux signing remains outside this integration.

Linux's stable package name is `megamek-launcher` under `/opt`; the macOS
bundle identifier is `org.megamek.launcher` under `/Applications`.
The Linux packages install an application menu entry and icon. jpackage's
`--linux-shortcut` builds the entry from `src/distribution/linux/MegaMek Launcher.desktop`; its
`StartupWMClass=org-megamek-launcher-DesktopLauncher` matches the window class Java derives
from the main class, so desktops group the launcher window under that entry and icon. The
launcher starts the AWT toolkit on the main thread to keep that class stable, and sets the
same icon (16–256 px PNGs from the Windows icon) on its window. The packages also ship
`src/distribution/linux/desktop-entries` (via `--app-content`, under
`/opt/megamek-launcher/lib/desktop-entries`): hidden (`NoDisplay=true`) MegaMek, MekHQ and
MegaMekLab entries whose `StartupWMClass` matches the class of the games' windows
(`megamek-MegaMek`, `mekhq-MekHQ`, `megameklab-MegaMekLab`, from the main classes the
launcher starts), with the games' own 256 px icons, so docks and task bars name and badge
game windows. Their `Exec` opens the launcher. The overridden `postinst`/`prerm` and
`megamek-launcher.spec` (jpackage 21's templates with the desktop steps replaced) run
`desktop-integration.sh`, which registers all four entries with `xdg-desktop-menu` in
`/usr/share/applications`: left alone, `xdg-desktop-menu` picks the first writable
`XDG_DATA_DIRS` entry, such as Flatpak's export directory. It also removes copies earlier
builds left there, and never fails the package transaction. The RPM registers them in
`%posttrans` and removes them only on uninstall, so upgrades keep them. CI checks the
entries, icons and scripts.
Both own only application files. Registry, settings, logs and installed
games live in independent user paths and must not be overwritten by package
upgrades. The Windows MSI retains its per-user installation folder and
upgrade UUID described below. The archive tasks are still available for
development (including `verifyProvidedArchive`), but are not part of the CI installer contract.
The MSI keeps the permanent upgrade UUID and the per-user default binary directory
`%LOCALAPPDATA%\Programs\MegaMek Launcher`. Welcome shows the folder with a
**Change…** button that runs an immediate WiX DTF custom action (built by the
`windowsInstallerFolderPicker` Gradle task from `src/distribution/windows/folder-picker`)
showing the standard Windows folder dialog. The result is always a dedicated
`MegaMek Launcher` folder inside the user's pick, because the installer owns
`INSTALLDIR`; folders the user cannot write to without
elevation are rejected, and so is any pick that overlaps the launcher's own state
folders under `%LOCALAPPDATA%` (`MegaMek Launcher` or legacy `MegaMek`) or that already
holds other files, unless it is the current or recorded install (or a launcher in the
jpackage default folder). A grey hint under the folder tells users that games can be
installed anywhere from the launcher later, since game payloads use their own folders.
Because MSI never redraws a dialog after a custom action,
**Change…** switches between two identical Welcome dialogs. An HKCU `InstallDir`
value records the folder; AppSearch restores it for interactive and silent upgrades
unless the command line sets `INSTALLDIR`, and the launcher's self-update accepts
the recorded folder. This is
separate from mutable registry state under `%LOCALAPPDATA%\MegaMek Launcher`,
which MSI removal must not own. Its self-contained WiX 3 UI override shows
`[INSTALLDIR]` on Welcome after MSI directory costing, then a modeless progress
dialog before `ExecuteAction` (a modal dialog there would block the install).
Welcome has a checked-by-default Create a desktop shortcut option. This uses
jpackage's own conditional `DesktopFolder` shortcut component, not a shell
script: unchecking it disables that component. An HKCU installer-owned opt-out
registry component records only the unchecked choice; AppSearch restores it
before `RemoveExistingProducts` during silent `/qn` upgrades. The build moves
jpackage's `RemoveExistingProducts` from before `CostInitialize` to right after
`InstallInitialize` (`src/distribution/windows/schedule-upgrade-removal.ps1`), so the
previous version is removed inside the installation transaction: a failed upgrade
rolls back to the previous launcher's files instead of leaving none. CI verifies it.
jpackage also adds a WiX `RemoveFolderEx` row that deletes `INSTALLDIR` recursively on
uninstall, and an upgrade uninstalls the previous version, so launchers up to 0.14.43
deleted everything a player had put in the launcher folder, games included. The build
deletes those rows (`src/distribution/windows/remove-recursive-folder-removal.ps1`);
Windows Installer still removes the files it installed. Because an upgrade runs the
previous version's own cached uninstall, the immediate `DisableOldRecursiveRemoval`
custom action first deletes the `RM_RF*` values under each
`HKCU\Software\MegaMek\MegaMek Launcher\<version>` key; without them the old
`WixRemoveFoldersEx` action, which continues on error, finds no folder to recurse into.
It runs PowerShell through WiX's native `WixQuietExec64`, because a DTF custom action
cannot unpack itself in the execute sequence, which silent self-updates rely on. It fails
closed: if PowerShell can't start, the launcher key can't be listed, a value can't be
deleted or read back, or one remains, setup stops before anything is uninstalled. Only a
missing launcher key counts as success; an unreadable one does not.
The build script and CI both check that no rows remain and that the action runs before
`RemoveExistingProducts` and is not marked to continue on error. The launcher itself refuses
to install, import or locate a game inside, or around, its own program folder on every
platform, and never suggests a folder inside a game folder or its own folder.
An interactive upgrade may change that choice on Welcome. Removing the MSI
removes only its owned shortcut and preference component, not unrelated desktop
entries. The Start menu shortcut is independent. The interactive completion
screen displays a checked Launch MegaMek Launcher box on the interactive finish
dialog; only the finish button publishes the launcher custom action. Both
options use one native WiX CheckBox control each, with the label inside its
clickable area. The cropped artwork occupies only the left side of Welcome and
Finish; the right-side controls sit on the native light dialog background, not
a baked cream panel. Silent `/qn` MSI upgrades cannot run that UI action.
The installed EXE and MSI icon share an ICO derivative of MegaMek.png; the
left-strip wizard BMP and progress banner derive from bundled first-launch art.
The MSI artifact keeps the Gradle version in its filename, while Windows
Installer ProductVersion uses the numeric portion (for example, `0.1.0` for
`0.1.0-SNAPSHOT`), as required by jpackage/MSI.
Regenerate the BMPs with Pillow using
`python src/distribution/windows/msi/generate_art.py`; the source artwork stays
in `artwork/`. Static MSI table inspection cannot certify an interactive
installation; this build never runs `msiexec`. These icons
do not change Windows Explorer's `.msi` file association. The internal
`mm-launcher` CLI name remains compatible.
The macOS app bundle includes a MegaMek.png-derived ICNS in `Contents/Resources`.

## Manual launcher releases (Core and Experimental)

`Publish launcher release` is a separate, manual-only entry point in
[launcher-release.yml](../.github/workflows/launcher-release.yml). Its required release type selects
the channel and the branch it must be dispatched from in official `MegaMek/mm-launcher`:
`experimental` (a GitHub prerelease, never latest) and `cut-core` (the first stable release of a line)
run from **main**; `core` (a stable hotfix) runs from `releases/<major>.<minor>`. There is no version
input. The workflow reads the version committed
at dispatch and increments only its patch number on a run-specific
`release-candidates/<version>/<run-id>` branch. For example, committed `0.14.5` produces
a `0.14.6` candidate while the dispatched branch remains `0.14.5` throughout builds and publication.
Versions are canonical `major.minor.patch` within Windows Installer's numeric limits; a patch
at 65535 fails rather than silently rolling into a different minor version.
It must be unused (with or without a `v` tag prefix). Both channels share one patch counter per
`major.minor` line, so it must be newer than every published release in its line, and no newer line may
be released yet. A release branch's committed version must belong to that branch's line, and `main`
refuses Experimental releases while a cut's `releases/<line>` exists but `main` hasn't moved on.
Existing tags and releases, including drafts left by failed runs, are not reused.
The workflow serializes publication attempts without cancelling an in-flight attempt.

Preparation first validates the candidate using read-only access. A dedicated GitHub App then
creates a Git tree differing only in the version literal in `build.gradle.kts`, verifies the
tree and single parent, and creates the candidate branch without touching the dispatched branch.
At preparation, that branch must still match the dispatched
commit; an intervening change or stale queued dispatch fails instead of overwriting newer work.
The version file's formatting and other content are preserved.

The workflow then calls the existing native-installer workflow, including all four platforms'
required headless tests and offline
release tooling tests. Every checkout and build identifier uses the exact candidate
commit, not the older workflow-triggering SHA. Publication requires that entire called workflow
to succeed. Only the publication job receives workflow-token `contents: write`; ordinary CI
and preparation keep that token read-only. The App's short-lived Contents-write token is
restricted to this repository, used only for candidate creation, revoked at the end of preparation,
and never passed to installer/test jobs or publication. Apple signing credentials are separately
confined to official release preflight and enabled macOS setup, never Windows/Linux or ordinary PR build steps.
Artifacts come from the current workflow run, not a previous build or independently selected
latest artifact. A read-only release-assets job validates the complete native build outputs
and optionally signs the Windows MSI. It also binds both enabled Apple notarization records
to the Mac packages and their post-stapling checksums. It uploads the final fourteen-file installer/archive/Flatpak/checksum set as
one immutable artifact. Publication and finalization both download that exact artifact ID,
not the unsigned build outputs or a name selected from the newest run. Artifact IDs are captured
as job outputs, so finalization-only reruns retain the original signed bytes even when the
workflow attempt number changes. No Windows signing credential is passed to native builds.

### Avoiding redundant CI after publication

Candidate commits retain a `Launcher-Release-Run` trailer identifying their original
workflow run. After finalization pushes that commit to main, the ordinary native workflow
first runs its offline tooling tests and a read-only `launcher_release.py ci-plan` check.
Only an official main push without a pinned source input can reuse release verification.
PRs, forks, manual native builds and reusable candidate builds always run all four platforms.

The check does not trust a bot identity, commit title or trailer by itself. Before emitting
`build_installers=false` and `run_desktop_tests=false`, it verifies the pushed checkout,
published stable tag SHA,
exact version-only tree/single base parent, run-specific candidate branch, and official
manual release workflow at that same base. The original prepare, tooling, four native
build/test jobs and publication job must all have succeeded. It checks the latest execution
of each job, including successful jobs retained when only failed finalization is rerun.
Finalization/the overall run may still be in progress when the push arrives; publication
success is the relevant completed prerequisite.

After publication, a read-only step checks the public release against the original local
installer/checksum bytes and writes `launcher-release-provenance.json`. The same publish
job retains it using immutable v4 Actions artifacts, named
`launcher-release-provenance-<run-id>-<publish-attempt>`, without overwrite, for 14 days.
Recording/upload failures are visible but nonblocking: this evidence enables a CI
optimization, not publication safety, and its absence must cause normal installer builds
and desktop tests.
For signed releases, the record also retains Windows signature verification tied to the final
MSI digest, candidate, and approved certificate. CI reuse verifies that binding in addition to
the ordinary asset IDs, sizes and digests. Enabled Apple releases also retain both platform
notarization records bound to the final PKG digests and approved team/identity. Existing unsigned
schema-1 provenance remains valid.

The gate uses the successful publication job's attempt, not the overall run's latest
attempt, so finalization-only reruns can retain valid proof. It checks the artifact's
original run/base identity and archive SHA-256, then reads only one JSON file (16 KiB
uncompressed, 64 KiB archive maximum) without extraction. The record must bind the
repository, version, candidate SHA, run/attempt, release ID and all ten original asset
IDs, sizes and SHA-256 digests. Current public metadata is checked against that independent
record, including exact official URLs and updater-compatible installer sizes. Deleting and
re-uploading assets cannot satisfy the gate merely by keeping their names and URLs.
No installer is downloaded again. Missing/expired provenance, missing publication or
unconfirmed successful jobs means normal installer builds and desktop tests, with an
explicit explanation.
Malformed/mismatched provenance or API failures fail explicitly, never silently skip tests.

The native tooling job and advisory desktop-selection job use repository-scoped `actions: read`
alongside `contents: read` for provenance lookup; the release caller permits that read-only
scope. No App credentials or write permissions are introduced. Both matrices depend on
their respective outputs from the same shared verification command.
The workflow summary links to the original verified release run when duplicate builds are
skipped. The independent advisory workflow skips actual window tests only for verified
release-version-only main pushes, not because the publisher ran native desktop tests.
PRs, ordinary main changes, manual dispatch and weekly runs keep all four desktop jobs.
Changes to the shared scripts also trigger the advisory workflow. Neither workflow can
publish a release. Verification errors stay visible; they are not silently accepted.

Explicit Actions run names identify **Launcher build checks** and **Desktop UI checks**,
including event and branch. They no longer inherit misleading candidate-preparation
commit titles. Two quick post-publication workflow entries still appear even when both
matrices are skipped; ordinary PRs gain one lightweight desktop-selection job.

The default `test` task excludes `archive` and `native-gui` tags and forces headless mode.
It still compiles all tests and runs backend/material safety checks, safe Windows helper
execution, deterministic UI components/state, and the actual automatic-check worker.
Mixed classes retain their headless-safe methods in this gate.
The headless task also declares `.github/workflows/launcher-*.yml` as inputs, so a workflow
edit reruns the structural contracts instead of reusing an old `UP-TO-DATE` result.
`nativeGuiTest` selects only
display-dependent methods, requires actual execution rather than an all-skipped success, and
runs in the independent [advisory desktop workflow](../.github/workflows/launcher-gui-smoke.yml)
on PRs, ordinary main pushes, manual dispatch, and a weekly schedule across all four
platforms (Linux uses Xvfb). Failures stay visibly red with retained reports; there are no automatic retries,
`continue-on-error`, or release dependencies on that workflow. Its jobs must not become
required branch checks.

Before any release/tag write, [launcher_release.py](../scripts/launcher_release.py) requires exactly
the seven expected installer/archive/Flatpak and checksum pairs, nonempty regular files, matching SHA-256 values, and
installers no larger than the updater's 300 MiB limit. It creates a new lightweight `v<version>` tag
at the tested commit, uploads all fourteen files, and requires GitHub's uploaded state, immutable IDs,
sizes, exact download URLs, and SHA-256 digests to match. A temporary GitHub draft is only an
upload implementation detail: no human draft-review gate is added. After all checks, that same
job publishes the release. A Core release is a normal stable release whose latest-stable endpoint,
consumed by the native updater, is verified; an Experimental release is a prerelease with
`make_latest: false`, labelled as Experimental, that only opted-in launchers read from the release
list. Release notes are generated from the previous release of the same channel.

Only then does a separate finalization job obtain a fresh, repository-scoped App token.
It re-verifies the candidate's exact parent, base blob and version-only tree; the public
release's complete assets/checksums; the tested tag SHA; and, for Core, the latest stable endpoint.
If the dispatched branch still matches the captured base, it advances that branch to the tested candidate with
`force: false`. An already-synchronized candidate is acknowledged without a write.
A changed branch or denied/ambiguous write fails explicitly as **version synchronization pending**;
the workflow never overwrites parallel work. A `cut-core` finalization instead creates
`releases/<line>` at the candidate, then moves `main` (still at the captured base) to the next minor
line's `.0` version with a version-only commit whose parent is the candidate. A rerun acknowledges a
branch already created at the candidate and a `main` already moved to the next line.

While the release is a draft, GitHub can return an `untagged-...` download URL.
Staging accepts either the final versioned URL or the temporary URL derived from
that same draft's official `html_url`, with the exact asset filename. A different
host, repository, temporary release, version, filename, query or fragment is rejected.
After publication, only the final `v<version>` URL is accepted, both in the
publication response and the latest-stable response. The asset IDs, uploaded
state, sizes and SHA-256 digests are still checked at every stage.

No write is retried automatically, no existing asset/tag is replaced, and no automatic rollback
deletes release evidence or reverts a version commit. A failed build or unpublished draft leaves
`main` unchanged; the candidate branch remains available as evidence. Failed installer jobs can
be rerun using the successful preparation outputs and exact SHA; their same-run CI artifacts
are replaceable to prevent upload-name collisions. This never permits overwriting public
release assets. Rerunning all jobs does not reuse an existing candidate branch.
A failed publisher can leave a tag, draft, or public release: inspect remote state before
any retry, and never blindly rerun publication after an ambiguous result.
Publication and a branch update are separate GitHub operations, not an atomic transaction.
After successful publication with failed finalization, rerun **only finalization**, retaining
the same candidate/base outputs and installer artifacts; do not rebuild, republish, or
dispatch another patch. If main has advanced independently, the guard keeps rejecting the
candidate: an authorized owner must review manual version synchronization that preserves
newer source changes, rather than forcing the old candidate onto main.
The workflow never installs packages, assembles a game suite, or updates an
installed launcher on a runner. A real self-update test requires separate explicit authorization
to publish and to upgrade an older Windows MSI installation.

### Optional Windows signing

Windows signing uses [Azure Artifact Signing](https://learn.microsoft.com/azure/artifact-signing/)
(formerly Trusted Signing). The scope is the **Windows launcher MSI only**, not game archives, the
portable Windows archive or Linux/macOS installers. Ordinary PR, main-push and manual native CI
builds stay unsigned and never sign in to Azure. Only the official manually dispatched release
workflow signs release assets; a separate manual rehearsal signs test-only builds.

Leave `LAUNCHER_SIGNING_ENABLED` unset or exactly `false` until a release should be signed. The
disabled path preserves all seven installer/archive/Flatpak and checksum pairs byte-for-byte and
needs no Azure configuration. Any other nonempty value except exactly `true` is an error, not
permission to fall back to unsigned publication.

#### What gets signed

The Windows job of the native installer workflow builds with `-PwindowsSigning=azure`, which signs
while Gradle builds:

1. The app image's `MegaMek Launcher.exe`. jpackage builds the app image separately
   (`windowsAppImage`) so the launcher is signed before WiX packages it. The launcher is always
   signed, whatever signature state jpackage left it in. Bundled runtime binaries keep their
   vendor signature; any that have none are signed with ours, and the build log and verifier
   report how many (none with the current Temurin runtime).
2. The `LauncherFolderPicker.CA.dll` folder-picker custom action embedded in the MSI.
3. The MSI, after the upgrade-removal scheduling edit, so nothing changes it afterwards.

Every signature uses SHA-256 and the `http://timestamp.acs.microsoft.com` timestamp server.
Artifact Signing certificates are valid for only three days, so the timestamp is what keeps a
signature valid. `scripts/sign_launcher_windows.ps1` calls a pinned Windows SDK `signtool` with
the pinned Artifact Signing client (`scripts/install_windows_signing.ps1` verifies both by
SHA-256) and authenticates only through the Azure CLI session from OIDC. The client needs the
.NET 10 runtime, which the workflows install with `actions/setup-dotnet`.

Before upload, `scripts/verify_launcher_windows_signature.ps1` requires a `Valid`, timestamped
signature on all three files. Each must be signed by the configured publisher common name and
chain to a `Microsoft ID Verified CS *` issuer under
`Microsoft Identity Verification Root Certificate Authority 2020`. Artifact Signing rotates its
certificates daily across more than one intermediate, so the three files may have different
issuing CAs. Every other app-image binary must be validly signed. The verifier writes each
file's signer and chain to the job summary, and a bounded schema 2 record binding the
publisher, the MSI's issuer, version, source commit and final MSI size and SHA-256 digest. Gradle
writes the MSI checksum after signing. The release job runs on Linux and never re-signs: it only binds that
record to the staged bytes (`scripts/launcher_signing.py verify-windows`). The publisher,
provenance recorder and finalizer validate the same binding. Signed release notes name the
publisher and Azure Artifact Signing; disabled release notes keep saying the installer is unsigned.

A missing signature or timestamp, a wrong publisher or root, a stale checksum or a record
mismatch stops publication. There is no unsigned fallback and no nonblocking signing step.
Published assets and tags are never overwritten.

#### Azure setup

These are one-time owner actions in the Azure portal; this repository does not perform them.

1. In the Azure subscription, register the `Microsoft.CodeSigning` resource provider, then create
   an **Artifact Signing account** in a supported region. Its endpoint is
   `https://<region>.codesigning.azure.net`, for example `https://eus.codesigning.azure.net`.
2. Give the person validating the identity the **Artifact Signing Identity Verifier** role, then
   complete a **Public** identity validation (organization or individual developer; portal only)
   and create a **Public Trust** certificate profile from it. The certificate subject common
   name becomes the publisher Windows shows.
3. Register an **Entra application** for CI. Add a federated credential for GitHub Actions with
   entity type **Environment**, environment `windows-signing` and the repository that runs the
   workflows. The subject must match the one GitHub issues. This repository uses GitHub's
   immutable subject format, which adds the owner and repository IDs:
   `repo:MegaMek@13810529/mm-launcher@1389647105:environment:windows-signing`. Keep the
   portal's ID-based suggestion; the name-only `repo:MegaMek/mm-launcher:...` form fails the
   Azure login with `AADSTS70021`. For a fork, read its prefix from
   `GET /repos/<owner>/<repo>/actions/oidc/customization/sub` (`sub_claim_prefix`) and append
   `:environment:windows-signing`.
4. Grant that application the **Artifact Signing Certificate Profile Signer** role on the
   certificate profile (or the account). It needs no other role and no subscription access.
5. In GitHub, create the `windows-signing` environment and limit its deployment branches to
   `main` (Experimental releases, Core cuts and rehearsals) and `releases/*` (Core hotfixes).
   Only jobs in that environment can obtain a token Azure accepts.

Both Core and Experimental releases are signed with the same certificate profile, so they share
one publisher name and one SmartScreen reputation.

#### Current setup

| Item | Value |
| --- | --- |
| Validation | Public, individual developer (the project lead) |
| Signing account | `megameksigning` in resource group `megamek-signing`, East US, Basic tier |
| Certificate profile | `MegaMekLauncher` (Public Trust) |
| Publisher | `David Nawton`; Windows shows this personal legal name, not a team name |
| Entra app | `mm-launcher-signing`, with only the Certificate Profile Signer role and no client secret |

Do not delete or recreate the certificate profile: SmartScreen reputation builds on it, and a new
profile starts from none. Showing an organization name instead would need an organization
validation of a registered legal entity and a new profile.

#### Repository Actions variables

All values are variables; no secret is stored.

| Setting | Value |
| --- | --- |
| `LAUNCHER_SIGNING_ENABLED` | `true` only when releases should be signed |
| `AZURE_CLIENT_ID` | Application (client) ID of the Entra app, a GUID |
| `AZURE_TENANT_ID` | Directory (tenant) ID, a GUID |
| `AZURE_SIGNING_ENDPOINT` | `https://<region>.codesigning.azure.net` |
| `AZURE_SIGNING_ACCOUNT` | Artifact Signing account name |
| `AZURE_SIGNING_PROFILE` | Certificate profile name |
| `WINDOWS_SIGNING_PUBLISHER` | The certificate subject's exact common name, for example `David Nawton` |

Release preparation validates every value before creating a candidate and captures them as job
outputs, so changing variables during a run does not change that run's identity or publisher.

#### Changing the certificate

Moving to another certificate, such as from a maintainer's personal test profile to the
project's release profile, only changes configuration:

1. Set up the new account/profile, Entra app, federated credential and role as above. A new
   tenant needs its own app.
2. Update `AZURE_CLIENT_ID`, `AZURE_TENANT_ID`, `AZURE_SIGNING_ENDPOINT`,
   `AZURE_SIGNING_ACCOUNT`, `AZURE_SIGNING_PROFILE` and `WINDOWS_SIGNING_PUBLISHER`.
3. Run the rehearsal below and check the signed MSI before the next release.
4. Remove the old federated credential or role assignment.

SmartScreen reputation follows the certificate, so the first releases under a new publisher can
show a warning until reputation builds.

#### Windows signing rehearsal

**Maintenance: Test Windows signing (no publication)** checks a certificate profile end to end
without a release. Dispatch it from **main**; it rejects other refs and events. It runs in any
repository, so a fork with its own Azure app, `windows-signing` environment and variables can
rehearse before the main repository is configured. It ignores `LAUNCHER_SIGNING_ENABLED`.

It runs the offline release tooling tests, validates and captures the Azure variables, builds the
Windows MSI at the dispatched commit in the `windows-signing` environment, signs it and
runs the same verifier. It then retains the signed MSI, its checksum and the verification
record as a 14-day `TEST-ONLY-Windows-signed-launcher-<run>-<attempt>` artifact. Use these to test
SmartScreen and Smart App Control behavior; do not distribute them. It has read-only repository
permissions and creates no candidate branch, tag, release or version change.

Offline release and signing contracts:

```powershell
python -B -m unittest discover -s scripts -p 'test_launcher_*.py'
```

These tests and the rehearsal do not prove SmartScreen reputation. That builds over time for
each certificate.

### Optional Apple signing

The production path is disabled preparation for Developer ID distribution, **not** confirmation of membership,
working certificates, notarization or a signed release. It uses our existing GitHub-hosted
Intel and Apple Silicon macOS runners; no dedicated Mac build machine or App Store submission
is required. A real Mac is still needed to validate the initial installation, first launch,
bundled Java/game launch and upgrade experience before activation.

`APPLE_SIGNING_ENABLED` is independent of the Windows `LAUNCHER_SIGNING_ENABLED` flag.
Leave it unset or exactly `false`; missing Apple settings/credentials are then irrelevant and
the ordinary Mac packaging path remains unchanged. Invalid nonempty flags fail explicitly.
Both platforms must sign/notarize successfully once enabled; no unsigned fallback is permitted.

After enrollment, configure the following repository Actions settings for an authorized rehearsal
or release. Setting the production enable flag requires separate explicit activation authorization:

| Setting | Kind | Value |
| --- | --- | --- |
| `APPLE_SIGNING_ENABLED` | Variable | `true` only when activating the approved Mac release path |
| `APPLE_TEAM_ID` | Variable | Approved 10-character Apple team ID |
| `APPLE_SIGNING_IDENTITY` | Variable | Exact user/team portion shared by both Developer ID certificates, such as `Approved Legal Name (TEAMID)`; do not include `Developer ID Application:` or `Developer ID Installer:` |
| `APPLE_NOTARY_KEY_ID` | Variable | 10-character team App Store Connect API key ID with notarization access |
| `APPLE_NOTARY_ISSUER_ID` | Variable | That team API key's issuer UUID |
| `APPLE_APPLICATION_P12` | Secret | Base64 export of Developer ID Application certificate **and its private key** |
| `APPLE_APPLICATION_P12_PASSWORD` | Secret | Nonempty password protecting that PKCS#12 export |
| `APPLE_INSTALLER_P12` | Secret | Base64 export of Developer ID Installer certificate **and its private key** |
| `APPLE_INSTALLER_P12_PASSWORD` | Secret | Nonempty password protecting that PKCS#12 export |
| `APPLE_NOTARY_PRIVATE_KEY` | Secret | Base64 contents of the API key's `.p8` private key |

The public identity must end in the captured team ID. Placeholder, development, ad-hoc and
Mac App Store certificates are not substitutes. Obtain the identities under the approved
publisher/account ownership, limit API-key permissions to what's required, and rotate/revoke
credentials deliberately. No credential value is committed or exported in job outputs.
The temporary keychain password is generated on the runner; Gradle receives only the public
identity and temporary keychain path.

Release preparation validates the enable flag, public settings and credential presence/base64
before creating a candidate. The manual release caller explicitly passes only the five Apple
secrets to the reusable build workflow, not `secrets: inherit`. The signing step is guarded by
both `runner.os == 'macOS'` and the release-only `apple_signing` input, whose default is false.
Ordinary native dispatch has no signing inputs. Before key import, the setup script requires
official main/manual dispatch, verifies the checkout and proves its version-only candidate
against the captured main SHA. The separate rehearsal requires the unchanged exact dispatched
main checkout instead; it cannot supply a candidate or arbitrary version. Forks, PRs and
arbitrary source commits cannot use either setup.

Each enabled Mac build creates a private task-owned directory and temporary keychain, imports
the two identities, permits the Apple signing tools to use them, and adds only that keychain to
the existing search list. The existing JDK 21 jpackage path receives `--mac-sign`,
`--mac-signing-key-user-name` and `--mac-signing-keychain`, signing the application and nested
native runtime before the PKG. It uses JDK 21's Java signing/entitlement profile rather than
inventing a different profile. Verification separately requires the approved app authority/team,
secure timestamps and hardened runtime for the app, launcher and bundled `bin/java`.
Entitlements and actual game launching must still be validated on a live Mac before activation.

The signed PKG is checked for the approved trusted Developer ID Installer. The check accepts
`pkgutil`'s Developer ID distribution status and the existing trusted-macOS status, requires
exactly one recognized status and the exact approved leaf identity, and rejects unsigned,
untrusted, unknown or ambiguous results. Rejections include the public `pkgutil` output in
the error so certificate/trust failures are distinguishable from output-format mismatches.
Do not override certificate trust to make a failing check pass. Read-only expansion
must contain exactly one correctly identified/versioned launcher with the expected native
architecture. Deep/strict code validation runs without executing the app. `notarytool submit`
waits up to 30 minutes for an **Accepted** result; rejection, pending status or timeout stops
the job. `stapler staple` and `stapler validate` must succeed; an explicit install assessment
must report accepted **Notarized Developer ID** software. No package is installed on CI.
Notarization occurs inside each Mac packaging job; overall publication still requires all
four native jobs and their required source tests to succeed.

Only afterward is the PKG SHA-256 regenerated and a bounded platform record written, binding
candidate, version, architecture, approved identity/team, notarization request and final
size/digest. Source failures cannot authorize publication. The same-run Mac proof artifact is
replaceable alongside its native package on a failed-job rerun; the final staging job verifies
both records and retains them with any Windows proof as one **immutable** artifact.
Publisher/finalizer download its captured ID and recheck both Mac package bindings; provenance
retains the same evidence for read-only CI reuse. Windows-only, Apple-only, both and neither
are supported, with accurate platform-specific release notes.

The `always()` cleanup step runs immediately after notarization, before installer inspection,
artifact actions or source tests. It restores the previous keychain search list and removes only
the owned temporary keychain/private files, including after partial import failures. Cleanup
errors are visible and fail the job. Runner cancellation/termination may prevent cleanup from
executing; GitHub-hosted ephemeral runners are required, not persistent/self-hosted workers.
No automatic resubmission or unsigned recovery is attempted after an ambiguous signing or
notarization failure. Inspect Apple submission/run evidence before an authorized retry.
After successful publication, rerun only finalization with its retained immutable final
artifacts; do not rebuild, re-sign or re-notarize already published packages.

Offline tests use mocked Apple commands and verify credential cleanup, guards, both architectures,
post-stapling checksums, rejected notarization, Windows/Apple combinations and publication,
finalization/provenance bindings. They do **not** prove certificate validity, Apple's service,
actual jpackage signing, runtime entitlements or macOS Gatekeeper/installation behavior.
Do not activate either signing mode from this preparation alone.
See [Apple Developer ID](https://developer.apple.com/developer-id/) and
[JDK 21 jpackage signing options](https://docs.oracle.com/en/java/javase/21/docs/specs/man/jpackage.html).

#### Apple signing rehearsal

Use **Maintenance: Test Apple signing (no publication)** to prove the configured Apple credentials and
notarization integration before public release activation. Configure the four public Apple
settings and five secrets above, but keep `APPLE_SIGNING_ENABLED` unset or `false`. The exact
identity spelling must match both certificates, not an informal account name. The rehearsal
uses a local configuration mapping to request signing; it does not change repository variables
or authorize any release.

The workflow is manual-only, has no source/version/identity override inputs, and rejects
nonofficial/nonmain origins explicitly before reading credentials. It captures the exact
dispatched main SHA, existing version and validated public settings, without a GitHub API
write or version-only candidate. Offline release tooling and each architecture's required
headless source tests must pass before that Mac imports private credentials. Both existing
GitHub-hosted Mac runner types are used; Windows/Linux builds and signing are not requested.

Dedicated rehearsal commands reuse the release keychain setup, jpackage signing and mandatory
Developer ID, timestamp, hardened-runtime, architecture, notarization, stapling and Gatekeeper
checks. Release setup retains its version-only-candidate verification. The `always()` cleanup
runs immediately after notarization, including on failure, before staging or any artifact action.
It restores the keychain search list and removes the temporary keychain and private files.
No installer or app is executed on CI.

Each successful Mac job stages only its exact final PKG, post-stapling checksum and record in
a flat directory, then captures its immutable artifact ID under a distinct architecture output.
The final job requires both IDs, downloads those exact same-run artifacts, and validates the
complete six-file set, source/version/team/identity, approval records and final-byte hashes.
Records carry `purpose: apple-rehearsal-only` and are rejected by production proof consumers.
Only after both platforms and aggregation succeed does it retain
`TEST-ONLY-Apple-signed-launcher-<run>-<attempt>` with `TEST-ONLY.txt` and a bound manifest.
Intermediate per-platform artifacts are not evidence that the whole rehearsal succeeded.
No public release, tag, candidate branch, version change, automatic launcher update, production
enablement, release-bot credential or Azure signing is involved.

After separate authorization and merge to official main, select **main** and dispatch the
rehearsal once. Notarization can take up to 30 minutes per architecture. On failure or timeout,
inspect the existing Apple submission/run evidence before retrying; do not automatically
resubmit, skip notarization or use an unsigned fallback.

After the entire workflow is green, authorized Mac testers may download the final artifact and
install the package matching their architecture on a disposable/test Mac. These are real
Developer ID-signed/notarized installers, not self-signed certificates, but are not public
release/update assets. Installation may replace an existing launcher because the package
identity is intentionally preserved; do not test over an everyday launcher or the only copy
of campaign/game data. Validate first installation/launch, bundled Java and all three games,
plus upgrade behavior with disposable data. Normal browser quarantine must be retained;
do not use quarantine removal or global trust changes as a substitute for Gatekeeper acceptance.
Real Mac results and separate approval are required before production activation.

Offline tests cover source/credential guards, release candidate preservation, shared native
verification, test-only proofs and aggregation failures. They do not establish live Apple
acceptance, certificate/private-key validity, runtime entitlements or actual installation.

#### Apple notarization status

Use **Maintenance: Check Apple notarization status (no submission)** from official **main**
to inspect existing submissions after a notarization timeout. Its two required UUID inputs have
no defaults. Copy the distinct Intel and Apple Silicon submission IDs from the run being
inspected; missing, malformed or duplicate IDs cannot start a query. Queries are read-only
against Apple and do not change repository contents or releases:
no build, signing, submission, waiting, stapling, installation, candidate, release or production
activation occurs.

The single Mac job rejects nonofficial/nonmain dispatch, checks out the exact dispatched SHA,
tests the offline tooling before credentials, and verifies checkout identity again before any
credential file is written. It needs only `APPLE_NOTARY_KEY_ID`, `APPLE_NOTARY_ISSUER_ID` and
the `APPLE_NOTARY_PRIVATE_KEY` secret. It does not require either P12, either certificate password,
the signing identity, or `APPLE_SIGNING_ENABLED`. The API key is decoded into an owned runner-temp
directory with mode `0700`; its `.p8` file has mode `0600`. The helper's temporary-directory context
removes it on successful query or failure, before any artifact upload. It imports nothing into
the keychain; cancellation also discards the ephemeral runner.

Each `notarytool info` response must be bounded, duplicate-key-free JSON, match the requested UUID
and report exactly `Accepted`, `In Progress`, `Invalid` or `Rejected`. Unknown/malformed replies
and native authentication/service errors fail visibly without retry or fallback. `In Progress`
is shown as pending, not accepted; a successful status query is not a successful rehearsal.
`Invalid` or `Rejected` retrieves the corresponding bounded, submission-bound JSON rejection log
and fails the job after reporting both statuses. The workflow retains available public JSON only
as `APPLE-NOTARY-STATUS-<run>-<attempt>`, including validated partial evidence on failure, and writes
a status table in its summary after complete queries. Native logs are downloaded into the owned
private temporary directory; only logs that pass every check are copied to a non-artifact staging
name and atomically renamed into the public `.json` glob. Malformed, duplicate-key, wrong-submission,
oversized and partially downloaded/copied logs cannot be published. These reports are diagnostic,
not signing/release proofs, and do not satisfy any release-publication verification.

The current rehearsal retains packages only after successful notarization and final checks.
If it timed out, its ephemeral runners no longer hold the original packages. Even `Accepted`
from this status query cannot recover, staple, verify or install those missing bytes. Inspect the
existing Apple result before separately authorizing another rehearsal; never infer release
readiness, automatically resubmit, or change the wait policy from a status result alone.

### Installed launcher self-update

Startup and Settings use the same update check. A single themed **Update now**
consent covers the exact offered version's download, checksum and native package identity
verification, launcher shutdown, and installation. Download/verification use the
shared cancellable operation progress and persistent diagnostics; handoff is
non-cancellable. No second launcher confirmation is shown; native OS authorization and
macOS's Installer wizard remain visible. Portable and development entry points are excluded.

#### Windows

The helper waits for the original launcher process to exit, checks the staged
checksum again, and launches Windows Installer with `/passive /norestart` and a
verbose diagnostic log. It starts the system `msiexec.exe` directly with
`System.Diagnostics.Process` (no shell launch) and waits on that process handle for its
exit code; `Start-Process -Wait -PassThru` can return early with no exit code when
another program intercepts the shell launch. The staged MSI is deleted only after that
exit code is confirmed and Windows Installer no longer owns its `Global\_MSIExecute` mutex
(up to 5 minutes; the mutex can outlive an installation, so an unowned or abandoned mutex
counts as idle); otherwise the MSI is kept and the result says why. The helper never
writes an empty result: anything unrecorded becomes `handoff failed: ...`. Empty reports
from older helpers are shown once as a failed update with both log paths, then
acknowledged so a later check can retry. It imports its own Windows PowerShell utility module
explicitly, avoiding incompatible PowerShell 7 module search paths inherited by
Java processes. Progress is visible without a setup wizard. Installer
exit 0 is successful; 3010 is successful with a restart-required notice, never
a forced restart. Failed or cancelled installations are not reported as success.
Only a successful installation reopens the fixed installed launcher entry point as
the updated launcher, after the completed report has been written atomically. After a
failed or cancelled installation the helper reopens that entry point when it still
exists (Windows Installer rolled back to the previous launcher), so the failure and
its diagnostics are shown; a non-zero installer result also copies the installer log
to `msi-update-installer-failed.log` so a retry does not overwrite it.

The helper's Windows PowerShell completion writer passes `[NullString]::Value`
to `File.Replace`; passing `$null` binds an empty backup path and leaves the
report pending. Both helper output and installer logs are retained beside the
registry. New pending reports bind the target version and helper PID/start time.
An active helper keeps its report and produces an informational finishing state.
An exited helper with an incomplete report requires Windows to confirm the exact
target's running and installed version before acknowledgement; the original
report is archived and reconciliation is recorded in local operation logs without
an interrupting popup. If Windows instead confirms the
old running version is still installed, archive the incomplete failed attempt
and allow a later check to retry, without claiming an upgrade. Reservations
without a recorded helper identity remain for review. New completed reports
retain the exact target even when cleanup warnings or reboot notices apply.
An exact, Windows-confirmed clean completion is recorded as a successful launcher-update
operation in local diagnostics, without a result popup or a notice attached to a newer update
confirmation or release-lookup error. Completed reports distinguish clean success from
successful installation with an actionable warning; reboot and cleanup warnings stay visible.

Legacy plain `pending` reports contain no target. Their helper is identified
by the encoded script's exact report path. Only when that helper is absent and
Windows confirms the current installation may the report be archived and checks
resume. The unknown previous result is recorded in local operation diagnostics, not
shown as a popup or claimed successful upgrade. These safely reconciled details are
also omitted from update confirmations and release-lookup errors; genuine failures,
reboot-required success, cleanup warnings and unresolved pending states keep their
existing presentation. Failure to save completion or recovery diagnostics is surfaced explicitly.
Changed, oversized, linked, malformed, or unverifiable reports remain
for review.

Material Windows regressions execute the real helper script with harmless
installer/launcher substitutes; they never run `msiexec` or install software.
They cover parent shutdown, real Windows PowerShell report replacement,
installer failure/cancellation, reboot-required success, checksum drift, cleanup
warnings, MSI retention until the installer exits and its mutex is released, report-write errors, and relaunch ordering. GUI tests exercise the
themed consent, and download tests cover byte progress and cancellation.

Run the self-update regressions on Windows; only the second command needs a display:

```powershell
.\gradlew.bat test --tests "*WindowsMsi*Test" --no-daemon --console=plain
.\gradlew.bat nativeGuiTest --tests "*LauncherUpdateDialogTest" --no-daemon --console=plain
```

#### macOS and Linux

The shared updater selects the exact published native asset, performs one streaming
size/SHA-256 verification, and stages only the owned installer. All five native installers
must fit the 300 MiB self-update limit before publication.
Existing native package inspection also checks the updater's exact entry point,
package version/release and architecture; macOS's receipt, Distribution and app
identities must agree, and its Distribution and app versions must agree.
The jpackage receipt version is `0`, not the app version. It reuses the existing package
expansion/listing, without a second package build or full-payload scan.

macOS qualifies only `/Applications/MegaMek Launcher.app/Contents/MacOS/MegaMek Launcher`
with matching `org.megamek.launcher` receipt and app identity. JVM architecture selects
Intel or Apple Silicon. The package's Distribution must declare exactly that application
identity at the mapped app version (launcher major plus one). The installed receipt
proves package identity; the app bundle proves the installed version. Download quarantine
is set, never removed. The helper uses `open -W -n -b com.apple.installer`, waits for the native
wizard to close, and confirms the receipt and app version before reopening the app.
Opening Installer alone is not success. Cancellation, Gatekeeper refusal, or an unchanged
version is a failed attempt; no security or permission controls are bypassed.

Linux qualifies the package-owned `/opt/megamek-launcher/bin/MegaMek Launcher` on x64.
An installed Debian package selects `.deb`; an installed RPM selects `.rpm`.
Debian uses the numeric launcher version without a revision suffix; RPM uses release `1`.
Package name, version/release and architecture must match both the running installation
and the downloaded package. Missing, mismatched or ambiguous ownership fails explicitly.
PolicyKit (`pkexec`, with a desktop authorization agent) authorizes a bounded installer
script. Package updates always need administrator rights, because the system package
database is shared; the update confirmation says the system will ask for an administrator
password. The script copies the download into a private root-owned directory, checks its SHA-256,
then uses `apt-get -y install` or `dnf -y upgrade`. It never enables downgrades,
disables trust checks, or feeds a mutable user-owned package directly to a privileged
package manager. Other Linux package-manager setups remain manual; they can use the
portable `linux-x64` archive, which only links to newer releases.

The helper waits for launcher shutdown, checks the installed target, and atomically
records completion before reopening. Failure or denied authorization does not reopen.
Owned staging cleanup never recurses; unrelated or changed files are preserved and
cleanup warnings remain visible, including when reopening also fails. Interrupted
package inspections terminate and reap their process and finish output collectors before
staging cleanup. Native reports use `launcher-update-result.txt`,
`launcher-update-helper.log` and `launcher-update-installer.log` beside the registry.
PID/start-time tracking, exact-version reconciliation, quiet clean success and explicit
failure/pending/warning handling use the same report lifecycle as Windows.
Registry, settings, logs and game installations are outside package ownership.

Existing macOS/Linux installations need one manual upgrade to a version with this support.
These installers remain unsigned and macOS packages remain unnotarized; normal OS trust
policy may require user action or refuse installation.

```powershell
.\gradlew.bat test --tests "*NativeLauncher*Test" --tests "*WindowsMsi*Test" --tests "*LauncherServicesTest" --console=plain
```

Native helper tests use harmless substitutes; Linux private-copy tests run without
elevation and never invoke a real package manager. A full native installation/reopen
smoke test requires a macOS/Linux host and separate explicit installation authorization.

### Release bot setup

An authorized administrator must complete this one-time setup before the automatic workflow
can commit a version:

1. Create a dedicated GitHub App for launcher releases. Grant **Repository permissions:
   Contents: Read and write**; Metadata read access is implicit. Webhooks and user OAuth
   authorization are not needed. Install it on the MegaMek organization with **Only select
   repositories: mm-launcher**. Organization approval may be required.
2. In the repository's **Settings > Rules > Rulesets > Protect Main Branch**, add that App
   to the bypass list with **Always allow**. A pull-request-only bypass cannot perform this
   direct version commit. Keep code-owner review and the other protections for everyone else.
   The App also creates and pushes `releases/*` branches: if a ruleset restricts those (or
   branch creation), give the App the same **Always allow** bypass there.
   If additional active rulesets restrict main writes, the App must be explicitly authorized
   there too; the workflow must not weaken or disable protections.
3. In **Settings > Secrets and variables > Actions > Variables**, add
   `LAUNCHER_RELEASE_APP_ID` with the App's numeric **App ID**, not its client ID.
4. Generate an App private key and store the entire PEM content as the repository Actions
   secret `LAUNCHER_RELEASE_APP_PRIVATE_KEY`. Never commit it or paste it into issues,
   pull requests, logs, or chat.

The bypass grants the App real repository write authority, not a server-enforced restriction
to one file. The workflow narrows its installation token to this repository and verifies that
the generated commit changes only the version file. Protect the App key and workflow changes.
GitHub App-authored main pushes trigger ordinary read-only CI. Proven release-finalization
pushes skip duplicate installer builds and post-release desktop tests through the guard
above; advisory desktop checks remain independent. These push runs cannot publish and
are never substituted for the release run's required installer/test matrix.
Missing configuration, denied bypass, or GitHub write failures fail explicitly; there is
no personal-token fallback.

Focused local checks (no native installer builds or network publication):

```powershell
python -B -m unittest discover -s scripts -p test_launcher_release.py
.\gradlew.bat test --tests org.megamek.launcher.distribution.WorkflowStructureTest --tests org.megamek.launcher.update.WindowsMsiUpdateTest --no-daemon
```

## Scope

MegaMek Launcher produces one versioned all-platform `tar.gz`. The user extracts the archive and starts
the entry point for Windows, macOS, or Linux from one fixed root. It is not an installer, does not
write startup integration, does not elevate, and does not contain or install a Java runtime. This
matches the current MegaMek/MekHQ single-archive distribution model; it does not infer any broader
platform or package policy from upstream assets.

The Java application JAR and resolved dependency JARs occur once. The ordinary Gradle
`application`, `run`, and `installDist` behavior continues to use `org.megamek.launcher.Main` for
developer CLI use. Desktop artifacts instead enter through `DesktopLauncher`, which opens the
existing GUI by default. The application's generic `distZip` and `distTar` tasks remain
intentionally disabled; the dedicated archive task owns the portable desktop distribution.

## Declared artifact and fixed root

The two declared outputs include the dynamic project version:

```text
MegaMek-Launcher-<version>.tar.gz
MegaMek-Launcher-<version>.tar.gz.sha256
```

The archive has one top-level `MegaMek Launcher/` root:

```text
MegaMek Launcher/
├── MegaMek Launcher.exe
├── MegaMek Launcher.app/
│   └── Contents/
│       ├── Info.plist
│       ├── MacOS/MegaMek Launcher
│       └── app/lib/*.jar
├── mm-launcher
├── README.txt
├── THIRD-PARTY-NOTICES.txt
└── third-party-licenses/
```

`MegaMek Launcher.app/Contents/app/lib/` is the one shared application/dependency payload. Owning the
payload inside the app bundle keeps the macOS app self-contained. The sibling Windows executable
and Linux script resolve that exact same directory. They use no cross-root symbolic links or hard
links, and the app does not depend on sibling mutable files. Windows and Linux users must keep the
extracted tree intact rather than moving an entry point away from the app folder.

Windows uses Launch4j's classic GUI header and an `asInvoker` application manifest. Its small
embedded Java bridge resolves the app-owned payload relative to the executable directory; it is
not a runtime. The macOS app is architecture-neutral Java/shell content with a normal `APPL`
bundle, `Info.plist`, and `CFBundleExecutable`. Linux's root script and the macOS
`Contents/MacOS` bootstrap are LF files with executable archive mode `0755`. Other regular files
are mode `0644`, directories are `0755`, and the archive contains no links.

Archive tasks disable source-file timestamps and request reproducible file ordering. The Java and
script content is expected to reproduce from identical inputs. No claim of bit-identical native
EXE output from independent rebuilds is made. The checksum task hashes only the one declared
archive path and writes a sha256sum-compatible exact-name line; it does not glob the distributions
directory.

## External Java and arguments

All entry points require Java 21 or newer and never download or install it.

- Launch4j searches compatible external Java and presents explicit missing/old-runtime messages.
- Linux honors an executable `$JAVA_HOME/bin/java`, otherwise `java` on `PATH`.
- macOS also asks `/usr/libexec/java_home` for Java 21+ before its `PATH` fallback so Finder
  launches do not depend on an interactive-shell environment.

The POSIX launchers quote the shared classpath and each path, forward arguments with `"$@"`, and
use neither `eval` nor constructed shell commands. The desktop entry point accepts only the
existing optional `--registry <absolute-path>` GUI override. Diagnostics are:

```text
MegaMek Launcher --version [--report <new-absolute-file>]
MegaMek Launcher --startup-check [--registry <absolute-path>] [--report <new-absolute-file>]
```

Diagnostics do not open Swing, access the network, or create registry state. `--report` exists so
automation can read a result from the Windows GUI-subsystem EXE; it requires an explicit absolute
new file and will not overwrite an existing file. Diagnostic output includes only version/build,
Java feature, packaged-code status, the code-source file name, and whether a registry override was
validated—never an absolute machine path, environment dump, or secret.

Java selected here starts MegaMek Launcher itself. It does not alter the independent per-game Java
selection, persistence, update/apply gates, recovery, or other launcher security behavior.

## Program files, user data, and integration

Everything in the extracted fixed root is program material and is treated as read-only by the
desktop bootstrap. In particular, the macOS launcher never stores mutable configuration inside
the app bundle. Existing launcher state remains outside the program root:

- Windows: `%LOCALAPPDATA%\MegaMek\launcher-registry.json`
- macOS: `~/Library/Application Support/MegaMek/launcher-registry.json`
- Linux: `$XDG_STATE_HOME/MegaMek/launcher-registry.json`, or
  `~/.megamek/launcher-registry.json` when `XDG_STATE_HOME` is unset

Linux desktop-file integration is not installed automatically. A future documented desktop-file
step may be offered as an explicit user action, not startup behavior.

## Verification and current qualification

`buildArchive` selects the canonical archive and checksum chain. `verifyArchive` checks the one
fixed root, all three entry points, exact application/runtime JAR set with no duplicate payload,
OS metadata and modes, path/case safety, absence of bundled JRE/JDK and source/state/credential
paths, and exact SHA-256 file. It extracts into a path containing spaces, metacharacters, and
non-ASCII text, starts from an unrelated working directory, passes an isolated absolute registry
path, and requires the report to prove that code came from the extracted application JAR. On a
matching host it natively starts that host's entry point. POSIX host tests also use missing and
Java 17 fixtures without changing system Java; structural tests check both POSIX scripts on every
host and run `sh -n` when `sh` is available.

`verifyProvidedArchive` is a separate, read-only mode requiring explicit `providedArchive` and
`providedChecksum` Gradle properties. It validates the dynamic expected names, existence,
structure, and integrity of those exact files. Its task graph includes test compilation and the
configuration guard but no staging, Launch4j, archive, or checksum producer, so a missing or wrong
checksum fails instead of being regenerated.

Archive verification is developer-only; the GitHub Actions workflow no longer
builds or verifies archives. It builds native installers on the following runners
and inspects checksums, metadata and runtime payload without installing anything:

| Runner | Tested architecture intent |
| --- | --- |
| `windows-2025` | Windows x64 |
| `ubuntu-24.04` with Xvfb | Linux x64 |
| `macos-15-intel` | macOS Intel |
| `macos-15` | macOS Apple Silicon |

Runner labels describe build coverage, not a minimum supported OS promise. The native-installer workflow does not create a Release, write
repository contents, use secrets, sign, notarize, or publish anything. The hosted CI run has
built, inspected, and uploaded all five installers on Windows, Linux, macOS Intel, and macOS
Apple Silicon; source tests also pass on all four runners. This does not certify installation,
upgrades, signing, or notarization on those hosts.
Windows ARM and Linux ARM are not qualified by this matrix.

## Licensing and signing limitations

Dependency JARs stay unmodified and retain embedded `META-INF` legal material, except that FlatLaf
is repackaged without its unsigned macOS native libraries (`com/formdev/flatlaf/natives/*macos*.dylib`),
which Apple notarization rejects and the launcher does not use. Packaging also
extracts available dependency `LICENSE`, `NOTICE`, and `DEPENDENCIES` files into the one common
`third-party-licenses/` location. This is not a claim about MegaMek Launcher's own source license: the
repository currently has no tracked root `LICENSE` or `NOTICE`, so a public licensing decision is
a future release prerequisite. No project copyright, trademark, icon, signing identity, or
notarization identity is invented by the packaging.

The current archive is an unsigned prototype and the app is not notarized. Users must not be
instructed to disable or bypass Gatekeeper, SmartScreen, or another security control.
Activating Windows signing, notarization and publishing releases remain explicit owner actions.
