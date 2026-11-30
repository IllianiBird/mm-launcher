# Official release and fresh-install contract

## Release metadata and transport

`releases` accepts only `megamek`, `mekhq`, or `lab`, mapped to the fixed public repositories
`MegaMek/megamek`, `MegaMek/mekhq`, and `MegaMek/megameklab`. The API origin is fixed to
`https://api.github.com`; there is no token, arbitrary URL, or custom API option. Pages are
explicitly bounded to 1–1000 and 1–50 entries. A full page says that another page may exist rather
than claiming to list everything.

Install requires an exact syntactically bounded tag and re-fetches `/releases/tags/{tag}`. Unknown
JSON fields are tolerated for API evolution, while duplicate keys, trailing JSON, malformed
required field types, duplicate assets, and metadata over 8 MiB fail closed. Drafts and missing,
ambiguous, non-`tar.gz`, zero/oversized, or malformed-digest selected assets are rejected.
Digest-less assets from this exact official boundary remain eligible. Prerelease is
reported but never interpreted as a version ordering signal. GitHub-generated source archives are
not assets and do not match the product-specific asset names.

The initial download must be an exact HTTPS `github.com/<official-repository>/releases/download/`
asset URL. At most five redirects are followed, only to a small fixed set of HTTPS GitHub asset CDN
hosts, with no userinfo, custom port, fragment, cookies, or credentials. Signed redirect URLs are
never printed. Connection, request/read, and two-hour overall limits apply. Downloads stream to an
operation-owned file, are capped at 2 GiB, report typed byte progress coalesced by the GUI, and must
exactly match metadata size before extraction. A valid published SHA-256 is enforced when present;
otherwise SHA-256 is computed while streaming that one exact body and retained as the attempt and
installed copy's authoritative local package identity. Streams close on all error and
interruption paths.
API HTTP and rate-limit failures are explicit. HTTPS plus GitHub's same-source digest is useful
integrity checking, not an independent signature.

GitHub allows only 60 unauthenticated API requests per hour per network, and it counts conditional
`304 Not Modified` responses against that allowance too. The GUI therefore shares successful JSON
responses from `api.github.com` between all of its checks for ten minutes, in memory and in
`<registry-name>.github-cache/` beside the registry so a relaunch reuses them. The exact-release
reads made just before a package download and again before Apply always ask GitHub and refresh
the shared copy, so a release withdrawn or replaced since discovery is never downloaded or applied
from cached metadata. Release-list paging
follows GitHub's `Link` header instead of requesting an empty page after a full one. Once GitHub
refuses a request for exceeding the allowance, further API requests fail immediately with a
message naming the local time GitHub accepts requests again, without spending more of the
allowance; responses already cached are still served meanwhile. Package downloads are never cached.

Imported-copy adoption reuses these exact repository, release metadata, asset-name, size,
SHA-256, transport, and safe-extraction boundaries, but it is not a fresh install: it stages the
package outside the registered root only for comparison and never publishes package files into
that root. It performs one package download per prepared attempt. Historical archives without a
published digest use the same computed local identity; archives that otherwise fail this contract
remain unsupported and launch-only.

The GUI's **Fetch releases** action uses bounded complete-record discovery and pages product
targets from records of the selected Core or Experimental channel, newest first. Experimental is
offered only when **Show Experimental game releases** is on. Page one contains the current product
exactly once.
Every displayed target requires all three product references to validate. Its source is the
exact record asset, retained through planning and revalidation rather than re-resolving latest.
There is no website pointer, unclassified repository-history, or inferred-channel fallback.
No picker metadata action downloads package bytes.

Empty Home has a separate frame-scoped current snapshot contract. One background attempt resolves
the three Core quick-install choices (six when **Show Experimental game releases** is on) while both
install segments are disabled and **Use existing installation** remains enabled. Unavailable
channels have disabled entries and explicit reasons. With Experimental shown, Experimental can
remain installable when the default Core has no record. Changing the option discards the snapshot. Failure or partial
availability exposes an explicit, deduplicated Retry. A successful immutable snapshot is reused
across re-render, cancel/close, Change location, and repeated planning; those paths do not reread
the current record inventory, unless the user explicitly retries unavailable choices.

## Archive and installation boundary

Apache Commons Compress 1.28.0 reads the official gzip/tar format; no shell command or downloaded
code runs. Limits are 100,000 entries, 512 characters per name, 2 GiB per file, and 6 GiB total
expanded bytes. Truncation/checksum errors fail. Only ordinary files and directories beneath one
top-level distribution directory are accepted. A conventional leading `./` is normalized.

Absolute, drive, UNC, traversal, backslash, ADS/colon, Windows device, trailing-dot/space,
case/Unicode aliases, duplicates, and file/parent collisions are rejected, as are links, hardlinks,
devices, FIFOs, sparse/unknown entries, multiple roots, and reserved `.mm-launcher` state. The
single wrapper directory is removed when publishing, so the selected destination itself is the
application root. `InstallationInspector` then verifies the supported static layout and that the
selected application is present. It does not classload or execute artifacts. The root folder's
created and modified times must stay the same across one full inspection. Network shares can
report them a moment late, so a changed root is inspected up to three times, a second or two apart,
before it fails. Where the file system reports a folder ID, a different ID fails at once.

The shared legacy/CLI installer requires the destination parent to already exist, be real,
canonical, and writable. The normal GUI planner may create at most four individually quoted real
parents beneath an existing writable ancestor after consent. With the ordinary GUI registry, its
managed payload/support-data root is `%LOCALAPPDATA%\MegaMek` on Windows,
`~/Library/Application Support/MegaMek` on macOS, and
`${XDG_DATA_HOME:-~/.local/share}/MegaMek` on Linux; a relative `XDG_DATA_HOME` is ignored.
Explicit `gui --registry` overrides and custom `LauncherServices` registries retain
`<registry parent>/installations` for disposable isolation. This placement does not move existing
records, install a payload directly as the shared `MegaMek` support root, or place payloads inside
`MegaMek Launcher.app`. Registry/receipt files remain outside each product/channel child. Leaf names
include the selected product and channel, such as
`MekHQ Core`, `MegaMek Experimental`, or `MegaMekLab Core`, so different quick choices
do not collide or misdescribe their contents. Installing the same product, channel, or exact
release again is supported (Experimental testers commonly keep several copies): the suggested
folder becomes the first nonexistent `Name`, `Name (2)`, `Name (3)`, … sibling, and the
registered name gets the first free ` #2`, ` #3`, … suffix when the friendly name is taken.
After the native parent chooser, a styled folder-name dialog preselects the same
`Program Channel` folder name (never a version: updates keep the folder, so a version would go stale) and keeps invalid input in place with an inline error. Cancel or
Escape changes no state. There is no separate installation-name prompt: the same friendly value
is registered automatically. The destination must be wholly
nonexistent—even an empty directory is refused. Registry/destination/registered-root
overlaps, explicit duplicate names, and linked or special ancestors fail preflight. Extraction occurs in a
random create-new sibling staging directory. Final move has no replace option and refuses a target
that appears concurrently.

Metadata, transfer, verification, extraction, static inspection, package inventory, and other
pre-publication planning are cancellable through typed checkpoints. A request closes only the
operation's active response and interrupts only its registered worker; archive and inventory loops
observe the request without executing downloaded content. The atomic cutoff occurs immediately
before `Files.move` publishes the extracted destination. If cancellation wins, the destination,
registry record, receipt, and channel setting are absent and only the random staging tree is
removed. If publication wins, cancellation is denied and final validation, registration, receipt,
channel finalization, and exact temporary cleanup run without interruption. A later failure keeps
the existing **NOT REGISTERED**, **REGISTERED**, and channel-salvage wording; it is never mislabeled
as cancellation and publication is not rolled back.

Only after final static validation does `RegistryStore.register` run. Existing legacy default
selection is preserved by registration; the first record supplies that compatibility field for an
empty registry. Independently, registration initializes only still-unset per-application
preferences for products actually in the new static record and never overwrites an explicit
preference. The normal GUI setup does not inspect Java. It initializes the exact
planned Core or Experimental channel once with check-on-open enabled, rechecks that no
unrelated registry/default drift occurred, and updates the compatibility default only for the
still-empty registry captured by the quote. The primary first-run route defaults to
`(MEKHQ, CORE)`; the two (or, with Experimental shown, five) popup routes bind their displayed fixed repository/channel pairs and
cannot silently alter the primary default or an existing installation's track. The same installer
requires exact product matching for
normal quotes: MekHQ is the three-program suite, while MegaMek and MegaMekLab are standalone.
Repository titles and extra/missing products cannot substitute for that binding. Normal, exact historical, and CLI managed installs always initialize check-on-open to true; there
is no global or new-install default. The normal backend does not read launcher Settings while
planning or installing. The simple
summary keeps the exact planned destination visible but has no passive update-behavior row and no
technical-details toggle or pane. Raw source, asset, digest, Java, and registry bindings
remain validated backend state, and operation logs retain errors. Existing per-copy channels are never rewritten. The CLI requires an explicit channel for each
fresh install and initializes check-on-open to true; its former channel mutation command is
rejected without writing.
Every record remains `updateEligible=false`; no Java is bundled and no game is automatically
launched.

A quick-install plan is explicitly marked as captured-current rather than historical. Its local
quote preparation accepts only the exact validated snapshot option and freshly captures
destination and registry/default state without another network
lookup. Before creating parents or requesting package bytes, installation re-fetches the exact
official repository/tag release metadata and requires release/tag plus asset
name/size/SHA-256/URL identity to match the quote. It does not re-read the channel pointer: pointer
advancement alone cannot retarget the install, while exact asset removal or identity drift fails
before transfer and requires fresh consent. The package body remains a single download.

Current-channel picker results go through the same normal planner, which refreshes the website
pointer and exact tag before displaying consent. A Browse-all selection uses the planner's exact
historical mode: it re-fetches only that repository/tag, applies the same asset/digest/product,
destination and registry checks, and records the chosen channel solely as that
new installation's immutable track. Install repeats the matching current-pointer or exact-tag lookup before any
binary transfer. Product/channel/source-mode changes invalidate stale picker objects rather than
retargeting them. The canonical historical-channel metadata needed to replace the unclassified
workaround is discussed in [the CI update proposal](../ci_update.md).

Normal installation and existing-copy import do not read, resolve, execute, or validate Java.
Missing or corrupt launcher settings therefore cannot invalidate an installation quote or prevent
package publication. Java is resolved only for launch or explicit launch preview. With no saved
default, the exact Java runtime executing MegaMek Launcher is validated and used automatically without
being persisted; an explicit default remains launcher-wide and has no per-copy override.

Before publication, current-policy hashes are made only from the pristine verified extracted
package. After registration generates its UUID, a receipt bound to that UUID, canonical root,
registration time, fixed repository/tag/asset identity, size, GitHub SHA-256, protected-path
contract, complete managed manifest, and excluded-file inventory is created beside the registry
in `<registry-name>.metadata/<uuid>.json`. The fixed-channel sidecar is then initialized only when
that exact receipt and registry binding revalidate. Same-channel transaction retries are
idempotent; another channel is rejected. Archives are not retained.

The first-launch display snapshot is separate from planning. It discovers complete records and resolves
the offered repository/channel choices (three Core, plus three Experimental when shown), caching repeated product release IDs during that attempt.
It performs no package transfer, Java validation, destination/state write,
or state write. Its two install segments are disabled while loading; direct existing-copy import
remains active. Opening its styled menu when READY performs no request. A failed attempt exposes
an explicit Retry command, while a successful snapshot and its labels remain cached for the frame
session. Selecting an available choice starts a fresh local quote from that exact cached option.
Before binary transfer, the captured record and all three references are revalidated without
following a newer current record. Mandatory record SHA-256 and immutable release/asset IDs remain
bound through transfer even when GitHub has no digest. Static inspection preserves per-program
versions and uses the primary product's build as the bundle display; ownership still requires
verified official bytes. Record-authorized archives must also report the expected primary version.

## Failure and recovery

Before downloading, the launcher checks that the destination's drive has three times the package
size free. If not, nothing is written and the result is "Not enough disk space" with the amount to
free.

Ordinary pre-publication failures remove only this operation's staging tree. Abrupt process or
machine termination can leave a sibling named `.mm-launcher-install-<uuid>`; it is private staging,
not a supported installation, and this milestone intentionally has no general cleanup command.
Do not launch it. Inspect it manually before removing only that specifically identified directory.

After publication, registration can still lose a race or fail. The valid final installation is
retained and the error explicitly says **NOT REGISTERED** and directs the user to the existing-copy
registration flow. It is never deleted because a user may already have observed it. This is a
bounded two-phase recovery story, not a distributed filesystem/registry transaction. The installer
does not touch existing game copies, migrate saves, update installations, select Java, or launch.

Receipt publication is a later bounded step. If it fails after registration, the valid
installation and registry record are retained and the error says **REGISTERED** and
**PREVIEW UNAVAILABLE**, never **NOT REGISTERED**. **Remove from launcher…** removes its receipt and other launcher-owned sidecars while retaining
every application-root file. The stale UUID/root/time binding cannot authorize a later
registration.

Fixed-channel publication follows receipt publication. If it fails, the valid registered copy is
also retained with explicit incomplete-setup/repair wording and remains launch-only; it is never
reported as a successful managed copy and cannot be assigned a channel later through GUI or CLI.

The GUI writes a terminal sanitized operation log outside both the destination and receipt metadata
in `<registry-name>.launcher-logs/`. A corrupt/unreadable registry or unsafe overlap prevents log
directory creation and produces a separate logging warning without hiding the original install
outcome. Standalone CLI arguments, output/exit behavior, package model, and lack of cache/resume
semantics are unchanged.

The GUI operation window is a compact map-style phase/progress surface, not a live technical
log viewer. While cancellation is safe its only bottom action is **Cancel**; after publication
wins, Cancel disappears and the window says that installation is finishing and must remain open.
Accepted pre-publication cancellation disposes progress and returns to the current page with
**Installation cancelled**. Failure remains in progress as one concise sanitized summary with
**Close** and failure-only **View details**; a retained published normal copy alone reveals
**Open Installations**. The generic error dialog is not duplicated.

On normal-install success the authoritative result reports whether the new record actually became
Main under the locked registry outcome. Progress closes immediately and managed Home reloads
without an install-complete modal or launch. Home shows a process-local map-accent notice naming
the installed product and observed version. It says **installed and ready** only when that result
became Main; otherwise it says to find the new copy in Installations while Home continues showing
the existing Main.
