# Graphical launcher checkpoint contract

`gui [--registry <path>]` opens Swing without changing the no-arguments CLI behavior. The default
registry is `%LOCALAPPDATA%\MegaMek\launcher-registry.json` on Windows,
`~/Library/Application Support/MegaMek/launcher-registry.json` on macOS, an
`$XDG_STATE_HOME/MegaMek` registry when configured, or `~/.megamek/launcher-registry.json`.
An absent registry is an empty first run. An existing unreadable or corrupt registry is reported
and is never reset. Its immediate launcher-owned parent is created only when the user consents to
a mutation and its parent is already a real directory. State/receipt files remain outside every
normal product/channel payload child; Linux keeps state and managed application data in their
respective XDG/fallback locations.

## Dialog buttons

Every dialog uses one footer: its actions are centred, equally wide (at least 88 scaled pixels),
and ordered main action first, then any other choices, then **Cancel** (or **Close**) last; a
right-to-left window mirrors the row, and a dialog cannot be narrowed below its footer. Small helpers such as **Copy**, **View logs**, or a link sit at
the footer's leading end. Enter presses the focused button, otherwise the main action, and Escape
cancels. A destructive main action (remove, uninstall, reset, replace) is danger-styled, is never
the default button, and the dialog opens with focus on Cancel. A progress dialog keeps **Cancel** in
its header beside the current step while the operation runs; its footer appears once there is a
result, ending with **Close**. Full-page surfaces such as the
Settings page and installation cards are not dialogs: their command bars stay right-aligned with
the main action last.

Every dialog's title bar names what the dialog is for (for example **Change default Java** or
**Rename installation**), never just **MegaMek Launcher**. That title is also the dialog's accessible
name. A progress dialog's title bar follows the operation's name, which also shows as a small line
above the current step.

## Managed application and settings model

Managed Home is application-oriented, not legacy-default-oriented. It has no visible Main
heading/caption. The union of statically recorded products determines whether MegaMek, MekHQ, and
MegaMekLab controls exist. Each application's primary segment captures its independently resolved
preferred `InstallationRecord`, displays **Program Channel (Version)**, and uses the existing
static reinspection, Java, coordinator, and launch validation without a GUI preview or confirmation.
Alternate rows are deterministic,
launch-only exact-record actions and never mutate a preference or fall back at click time.
The alternates list opens with the default copy, tagged **Default** and launching exactly what the
primary segment launches, so the list always shows at least two copies. Hover and press highlight
only the segment under the pointer, and a visible divider separates the arrow from the launch
segment.
Missing preferred folders show **Not found** on the launch button's detail line (accessible name
**Program (Version) · Not found**) instead of a recovery banner. Their primary launch segment is disabled, but usable alternate installations remain
available; known blocked alternatives are disabled. Genuine recovery/unavailable messages remain
distinct and use the existing **Installations** navigation, without an extra navigation button.

Registry schema 3 contains a strict `preferredInstallationIds`
application-key/installation-UUID map and no per-installation Java. Older pre-release schemas are
rejected without migration or aliases. Valid-but-stale references fall back
at runtime to the first matching registry record and remain stale until explicit user action.
Malformed/unknown keys or values fail closed. Registration/import fills only absent keys; removal
clears only values pointing at the removed UUID. Every mutation revalidates captured record
identity under the registry lock and uses flushed atomic replacement.

Installations has a centered title without explanatory subtitle and a scrollable map-style
card surface. Cards use their content height rather than filling fixed vertical blocks; the
automatic-check checkbox aligns with summary text and compact actions are vertically centered
on the right. The fixed top-level action row aligns with the visible card viewport's right
edge, including when a vertical scrollbar is present, without moving when cards scroll.
Every physical record shows its editable launcher-only name, known version, and fixed channel
beside one another on a left-aligned title row with a small gap before applications,
per-application preferred markers, and applicable check/recovery state. Repeated
launch-only/unavailable status is omitted when the provenance line already says it.
Version and channel are omitted when unknown; the channel
is not repeated on the applications row. Existing saved names are preserved, while a matching
generated version suffix is suppressed in the display to avoid duplication. The **Rename…**
action changes only the registry label, not the installation folder or application files; names
must be unique. Imported records show
**Imported copy · Launch only** and omit a channel rather than inferring one.
Top-level actions are **Install another version** and **Import existing installation**. Exact actions include **Use as preferred for …**, Check/Retry, Update, update recovery,
**Open location**, and **Remove from launcher…** when applicable. A copy with more than one
application offers **Use as preferred for all applications** first (one atomic write that leaves
applications the copy lacks untouched) and keeps the per-application choices in a
**Use as preferred for** submenu; a single-application copy keeps one direct
**Use as preferred for …** action. Managed/adopted cards also place
**Uninstall…** at the destructive bottom; imported cards do not. A pending uninstall exposes only
**Recover uninstall** instead of a new remove/uninstall action while its folder exists.
The uninstall confirmation offers a ticked-by-default **Also delete log files (logs and
data/logs)** check box; unticking it keeps the program logs.
Confirmed uninstall has one checking pass, labelled **Checking installation files**, and a removal
stage labelled **Removing official files** in the same progress dialog. Progress refreshes show
the latest state; a very short stage may finish between refreshes rather than being replayed.
Planning and removal retain one root/process lease;
immediate per-file verification, modified/custom-file retention, and recovery protection remain.
When the folder is positively confirmed missing, the card shows **Folder not found**, retains
its recorded applications/version and preferred markers, and replaces **More…** with **Locate…**.
It does not describe the copy as an incomplete managed setup or offer update/recovery controls.
**Locate…** opens a styled
**Installation not found** dialog with **Locate folder…**, **Remove from launcher**, and
**Cancel**. The dialog
is offered only after a fresh worker-thread folder check on every **More…** or **Locate…** click, not from cached
card status; a folder restored since rendering opens the ordinary menu instead. Cancellation
keeps the registration. **Locate folder…** asks for the folder the copy was renamed or moved to
and re-attaches the registration there only when that folder holds the same build and
applications, is not registered or overlapping, has no interrupted update, and, for a managed
copy, still has every official file with official hashes for its official jars. The copy keeps
its name, release type, update history, preferred/default selections, and launch options under a
new installation id; refused folders change nothing. **Remove from launcher** removes that exact registration and its owned metadata,
including validated interrupted-uninstall cleanup. It never reinstalls or recreates deleted
application files. A folder deleted after rendering also routes an affected launch or operation
to this dialog, including when containing directories were deleted or moved.
Unavailable filesystems, access errors, and unsafe paths are not treated as
deleted folders. There is no standalone GUI Preview action. Update is primary only when known available.
**Repair…** appears in the More menu for every registered copy, including imports, and replaces
the former Reset preferences and Repair installation items. It is disabled while the copy is
missing or has pending update recovery. Its confirmation asks users to close the suite, says it
clears the unit cache and re-reads the folder (and, for a launcher-installed copy, checks the
game files without downloading anything), and says that saves stay. An unchecked
**Also reset settings to defaults (a backup is kept)** option adds the settings reset below.
The offline step deletes only the regenerable caches shared with uninstall, then, for a copy the
launcher did not install, re-inspects the folder and refreshes the recorded build and products
when they changed. A stale selection is rejected. Cancelling is only honoured before the first
change; once caches are cleared the repair runs to the end so the result dialog can list what was
done. If the file check itself fails, that dialog still reports the completed steps (including any
settings backup) and says the game files could not be checked.

The optional settings reset keeps its program scope, and the result identifies the retained
backup location; a reset failure is reported without undoing the rest. The root coordinator blocks tracked
running games and pending updates. Users must close externally started suite apps as well.
Official receipt source determines package scope;
without a receipt, an unambiguous inspected product inventory is required. MekHQ resets MM,
MHQ and MML local settings; MegaMek and MegaMekLab reset only their own. MML's
`megameklab.properties.bak` is moved with the primary settings file. The operation leaves other
files (including saves and custom files) alone and never touches OS-global Java Preferences.
No matching files means no reset and no backup created. On a partial move failure, already
moved files are rolled back where safe; errors identify the backup for manual recovery.

When the offline check finds missing or changed game files on a healthy exact-release managed
copy (imported and adopted copies skip the check), a separate **Restore game files** dialog lists
them and offers **Download and restore**; nothing is downloaded without that consent. It identifies
the download size if known, asks users to close all suite apps, and explains in plain language
that missing or changed game files will be replaced, saves and settings stay, and users should
back up changed game files they want to keep. It does not display the installation name, folder,
release tag, or technical file details in the consent. The facade rechecks consented provenance before execution; the
backend enforces the root/live-process gate and transaction. Progress shows restoration counts
and warnings, while a failed repair points to pending update recovery rather than claiming success.
Repair is non-cancellable from the start in both UI and operation context; its progress displays
**Downloading installation files** with actual transferred bytes and package-download percentage
only, then indeterminate **Preparing installation files**, **Repairing installation**, and
**Finishing up**. The visible reminder is **Please keep the launcher open until repair finishes.**
There is no overall repair percentage. With no restored files the completion says
**Repair complete. No missing or changed installation files were found.**; otherwise it says
**Repair complete. Your installation is ready to use.** Extra unowned lib JARs show a separate
plain-language caveat, **Some added files may still affect the game. View logs for details.**,
while their paths and technical warnings remain in logs.
Selection is never a preference, and there is no bulk update.

Each eligible managed card directly shows **Check for updates when the launcher opens** near its
read-only channel/update status. It saves immediately off the EDT using the exact displayed
record/preference binding, stays selected as requested while disabled for saving, and reloads the
authoritative value on failure. Imported, incomplete, corrupt, missing-channel, and otherwise
ineligible records show no checkbox. The action menu has no update-check editor.

The title bar shows the packaged launcher version (0.14.5) or identifies a development build. Settings
uses equal-width, top-aligned columns at wide window sizes: Appearance, Releases (titled
**Releases and updates** on supported native installations), Game Java, and Diagnostics on the
left; the launcher-wide Launch options form on the right. At the default window size neither
column scrolls. At narrow sizes these groups stack in that reading order, with the bottom navigation
remaining visible and the sections scrolling vertically as needed. Settings utility buttons
share the dimensions needed by their longest label; Diagnostics holds **View logs** and **Report a
bug**. News titles, All news, Join Discord,
Play online, and Report a bug are unboxed accent-color links with underlines, keyboard activation, visible focus, and accessible link roles.
Custom links explicitly repaint on both focus gain and loss and draw the token focus ring around
the whole link. Check boxes use the look and feel's focus indication in checked and unchecked
states; selection color never replaces the keyboard-focus cue.
Home and the first-launch screen use the design tokens' game presentation: button labels and
the news title are drawn upper-cased in the condensed face, and their accessible names stay
sentence case. Settings, Installations, progress, consent, error and other dialogs keep the
app presentation with sentence-case labels. Game-mode caps are kept to short framing labels
(**Launch MegaMek**, **Install latest**, **Installations**); channel, version, *Not found* and update
counts render in sentence case on a detail line or badge, and the accessible name keeps the full sentence.
Control heights, spacing, padding, corner radius, border widths, text sizes and dialog widths come
from the shared design tokens (through `GuiScale.space`, `size`, `radius`, `padding` and
`font(base, style)`), chosen by role rather than nearest value: buttons, combo boxes and text fields
share `control.md`, the Home launch buttons use `control.lg`, page titles use `headline`, panel
titles `title`, field labels `label` and helper text `small`. Dialogs either take a `dialog.*` width
and pack to their content height or use `dialog.*` sizes outright. The launcher adds no per-program
size tokens and does not alter the shared values; the only literal metrics left are the main window
and its artwork geometry, minimum widths, layout breakpoints and scroll increments, which the tokens
do not yet describe.
Scene transitions are painted by the launch curtain on the frame's glass pane. Started as the GUI,
the launcher opens on the plain background. Once Home has loaded, an accent status line
(**MegaMek Launcher** *version* **// Link established**) and then **Welcome, Commander** in the
condensed display face type above it, sharing its left edge, with a block cursor after the
greeting and a muted rule drawing out under it from the left. The window then opens from a
horizontal centre line with accent edges, an accent hex grid lighting up over the page just behind
each edge and fading as the window opens. Once open, a leaning scan line sweeps once across the
page from left to right in about 1.6 seconds, trailing lit hexes that fade behind it, and corner
brackets close in on each Home launch button as the line passes it, hold, and fade; the page
already takes clicks, hovers and keys during the
sweep. Launching closes the window back to that line and shows the launch card described under
launch below. The hex grid is drawn once per window size and theme and dropped when the curtain
hides. An opening, a closing and the sweep each print the page once, at the screen's resolution,
and draw from that picture with the curtain opaque, so Swing does not repaint the page under every
frame; input in the window during the sweep drops the picture so hovers and presses show live.
The curtain repaints only the strips that change and animates only while something moves;
a click or key skips the greeting or an opening, and the curtain takes clicks, hovers and keys
from the page while it covers it. With reduced motion the greeting and the sweep are skipped,
openings are instant and the card is still. It uses theme roles, so the light theme gets a light
curtain. Only the GUI start greets; `showWindow()` alone does not. With **Play intro animation**
off, the greeting, openings and sweep are all skipped: the GUI start keeps the window hidden
until Home has loaded and then shows it on Home, and the launcher comes back from a game without
the opening or sweep, while launching still shows the card.
Settings starts with **Appearance**: a Dark/Light **Theme** select and a **Language** select side
by side at one shared width, then **Play intro animation** (on by default). A theme change applies immediately, re-renders the current page,
and is saved off the event-dispatch thread; a failed save reports an error without reverting the
visible appearance. The intro option applies from the next opening and is saved off the
event-dispatch thread in launcher settings (schema 7 and later; older schemas read as on). High
contrast is not offered until the design tokens define it.
**Language** offers **System language** (the default) or English, Deutsch, Русский
and Español, each named in its own language, in the same order as MegaMek's language choices. The
choice is saved off the event-dispatch thread in launcher settings (schema 8; older schemas read as
the system language) and takes effect the next time the launcher opens. The **Language** select
carries that as its tooltip; the note saying so appears under it only while the choice differs
from the language the launcher opened in. A language without a translation for some text shows that text in English. See
[localization](localization.md).
Loading and error states keep the same layout; there is no global automatic-check control.
**Releases** follows Appearance. It
offers **Show Experimental game releases** (off by default) with the warning that Experimental builds
help us test and may break things. Ticking it opens a confirmation (**Show Experimental game
releases?**) that repeats that Experimental releases are for testing and features may break or be
incomplete; **Cancel** or Escape leaves it unticked and saves nothing. Unticking needs no
confirmation. The option is saved off the event-dispatch thread in launcher
settings (schema 5 and later). It only adds Experimental to quick install, **Install another version**, and
adoption; it never changes an installed copy's channel. On supported native installations the
section is titled **Releases and updates** and also holds **Get Experimental launcher updates**
under the game option, sharing the one warning, followed by **Check for launcher update**.

Latest news appears on the managed home page as a corner-ticked panel (titled
**Latest news**) in the top-right corner of the artwork. It loads up to three dated headlines from MegaMek's official Atom feed in the
background once per window, links to the full posts, and always offers the blog archive when
offline. News dates are smaller muted labels, and full titles wrap within the panel width rather
than being truncated; tooltips and accessible names retain the date and title. The panel is
hidden when the window is too small for it to fit over the artwork. Remote article HTML is not
rendered in the launcher and news loading never delays navigation.

Home offers three community links: **Join Discord** opens the MegaMek Discord invitation,
**Play online** opens megamek.games, which lists public MegaMek servers, and **Report a bug** opens
the bug report helper. On the managed home they
sit on the right of the Installations/Settings row, which stays centered; when the window is too
narrow for both, the links move centered below that row so the buttons never wrap or clip. The
first-run home uses the same row with a single **Settings** button, so testers can opt in to
Experimental releases before anything is installed.

Launch options set per-application maximum memory (MegaMek, MekHQ, MegaMekLab), a graphics
renderer (default, Disable Direct3D on Windows, or OpenGL), additional Java arguments, and the MegaMek user
directory for every installation. The memory choices stop at this computer's physical memory (all presets
are offered when it cannot be read), though a saved or inherited larger value stays selectable, and the
memory group carries one short sizing hint under the MekHQ row. Settings edits the launcher-wide values inline: **Revert** and
**Save launch options** are enabled only while the form differs from the saved values, unsaved edits
survive Settings re-renders, and leaving Settings with unsaved edits asks **Save launch options?** with **Save**, **Don't save**, and **Cancel**. Save stays on Settings when a value is invalid and leaves only after the save succeeds.
The launcher's own window always draws without Direct3D on Windows (unless `-Dsun.java2d.d3d` is set
explicitly), because some drivers drop its partial repaints and leave the window black through the
intro; the renderer option above only affects the games.
**Launch options…** in an installation's More menu opens a dialog that edits overrides where each field can
inherit the launcher-wide value; **Reset all to launcher defaults** (a link beside the heading) sets every field back to inheriting, which
takes effect when saved. A **Copy launch commands** link in the dialog footer copies the commands used to start each application with the options as currently shown (including unsaved edits, which it does not save), for troubleshooting. Values are stored
next to the registry in `<registry>.launch-options.json`, separate from launcher settings, and an
unreadable file is reported and never overwritten. Imported installations adopt their existing
`-Xmx` from the application's `.l4j.ini` as an override. Java arguments must be options starting
with `-`; class path, module, `-jar`, `-Xmx`, argument-file, and informational flags are rejected.
The launcher adds no garbage collector option, so applications use the Java runtime's default
collector (G1). Generational ZGC lagged the user interface noticeably on the bundled Temurin
21.0.13. A player can still choose a collector (for example `-XX:+UseZGC -XX:+ZGenerational`) in the
Java arguments.
The launcher always passes `-XX:-UseBASE64Intrinsics`, after the player's Java arguments, to the
games and to its own JVM. This mitigates Java4Shell (an out-of-bounds write in the x86-64 AVX-512
Base64 decode intrinsic) on Java runtimes before 21.0.13.1. The bundled runtime is fixed from
Temurin 21.0.13.1 (`verifyBundledJava` refuses to package older toolchains); the flag remains for
players' own Java runtimes. The flag is shared HotSpot code, so ARM runtimes accept it.
Each launch from the window also passes `-XX:ErrorFile=<installation>/hs_err_launch_<id>.log`, after
the player's Java arguments, so a crash log can be tied to that launch (see **\<game\> crashed**
below). It is left out when the player's arguments already set `-XX:ErrorFile`, and **Copy launch
commands** never includes it.
The user directory is passed as `-Dmegamek.userDir`, which MegaMek 0.51.01 and later treat as
a launcher-managed override of the User Directory preference.

The launcher-update confirmation on every supported platform says **Version \<version\> is available.** and
**Close any running games before updating.**, with **Cancel** and **Update now** actions.
Clean, confirmed update completion is diagnostic-only: no success popup, confirmation
preamble, or extra detail in a release-lookup error.
The same cancellable download/verification dialog hands off to the native installer after consent:
Windows Installer, Apple's Installer, or PolicyKit and the installed Linux package manager.
The launcher closes before installation and reopens after verified installation success; on
Windows it also reopens after a failed installation, which rolls back to the previous launcher.
Failures, required computer restarts, staged installer cleanup/reopen warnings and unresolved pending
updates retain their existing presentation. Diagnostic-write failures are surfaced explicitly.

The effective game Java
section shows the feature and canonical selectable/tooltipped executable without exposing
persistence implementation details. Its heading and contents are left aligned, the path uses the
regular UI font, and the change action sits below the path on the left. A successful **Change default Java** validates Java 21+ off the EDT
before atomic publication. It is the sole explicit runtime for every registered copy and changes
take effect on the next launch. If no default is saved, the exact Java runtime executing MM
Launcher is displayed and used automatically without persistence. Invalid or corrupt explicit
settings fail visibly; absence is healthy. Settings sections use spacing rather than framed backplates. **View logs** opens a
map-style local viewer with selectable text and styled Copy/Close controls. **Report a bug** opens
a single modeless helper (opening it again focuses the existing one) with two steps: **Save
diagnostics ZIP…** (sanitized system details and operation logs, written off the EDT through a
temporary file, with a replace confirmation) and the primary **Open bug report form**, which opens
the repository's `bug_report.yml` form with environment fields prefilled and never sets `labels`.
It points game problems to each program's own Help → Report a Bug and offers **Ask on Discord**.
Error dialogs offer the same helper through a **Report this problem** link. A game that exits with
an error after Java crashed inside it (the crash log that launch named with `-XX:ErrorFile` exists
in its installation folder, or a Windows `0xC…` crash status) shows **\<game\> crashed**
instead of **Game exited with code N**: the exit code in hex with a plain meaning, the crash log
path and the game's logs folders that exist, and a **Report this problem** link to that game's prefilled bug form. The Game Java
selector uses the same launcher styling. No Java download, installation,
bundle, or generic Save settings action exists; Java acquisition remains deferred.

Home's Installations label is derived from installation-level in-memory results. It remains
**Installations** unless one or more checked records have a known update, when it shows an
**N updates** badge (accessible name **Installations (N updates)**). Unknown is never counted as an update. Late workers are
generation-bound and update that button on the EDT without replacing Home. Home offers no normal
Check/Retry/Update buttons or redundant status navigation. Pending recovery and launch
blockers remain exact-record actions in Installations. One top-left Home information area displays
only useful aggregate update state: **Checking for updates…**,
**All installations are up to date**, or
**Some installations could not be checked**. Available updates appear only as the Installations
count badge, not repeated in this area. It makes no all-current claim when imported or
unchecked installations prevent that conclusion. There is no separate middle status line and no
post-install “ready” notice.
A followed channel with no published suite record instead says
**Core/Experimental update information is not available yet** on Home and its
installation card (or a combined message for multiple unpublished channels). This remains
retryable and never counts as an update or an up-to-date result; request/validation failures
still say **Could not check**. A copy that followed a retired Milestone, Development, or Weekly
channel (a schema-1 channel sidecar), or that has no release type and a version older than the
first Core release (0.51.01, `FIRST_CORE_BUILD`), is never checked, adopted, or migrated. Its card is marked
**Legacy release · Launch only** and says **Still launches. Install a new copy to get updates.** It offers no check, update,
repair, or uninstall action, and is never shown as managed setup needing repair.

While no registered, present copy follows Core, the Installations header shows **Install Core** as
the primary (highlighted) action, left of **Install another version**. It starts the normal Core
install as a new copy at the default Core destination for the package that covers the registered
programs (MegaMek only, MegaMekLab only, otherwise MekHQ); existing copies are not changed. A copy
whose folder is gone does not count toward that choice, so with no present copies it is MekHQ. Each
card lists its **Preferred for …** marker directly under the name, above the release line.

Download bars paint percentage only, with localized human-readable byte detail below. Extraction
is indeterminate with processed-file detail and no bar string.

The empty first-launch screen uses the supplied artwork, a responsive token-surface action panel,
and design-token controls. Its joined split control keeps
**Install latest MekHQ Core** as the
large primary action for the fixed current Core MekHQ all-three-program suite. A distinct
arrow opens a look-and-feel popover with exactly **Install latest MegaMek Core** and
**Install latest MegaMekLab Core**. Only when **Show Experimental game releases** is on does it add
**Install latest MekHQ Experimental**, **Install latest MegaMek Experimental**, and
**Install latest MegaMekLab Experimental**, in that order. Each
available row shows its validated version. The popup contains neither a redundant MekHQ Core
row nor the full exact-release picker. It preserves ordinary menu actions, keyboard opening,
Escape, accessible names/descriptions, and opaque token selection contrast rather than plain OS
rows.
Successful rows need no validation tooltip; unavailable rows retain concise diagnostic details.
On initial empty Home, one frame-scoped background snapshot loads every offered choice. Until it
succeeds, both install segments are disabled and unfocusable while **Use existing installation**
stays enabled. Failure or partial availability exposes one explicit Retry command; retry
activation is deduplicated. READY labels and exact options survive Home reloads, page transitions,
confirmation cancellation/close, Change location, and repeated quote opens without another
current-channel request or loading flicker.
First-launch artwork uses a centered cover treatment without side bars. The bottom control deck
has no repeated application title; equal-width actions, each capped at the same
about-380 px (scaled) column as Home, are horizontally centered and top-aligned.
Compact layouts stack those actions and remain top-aligned and scrollable. Focus on either split
segment outlines the complete joined control, not only the arrow segment.

The visible, regular secondary **Use existing installation** action imports MegaMek, MekHQ, or
MegaMekLab and retains that caption. There is no Java prerequisite/download control or advanced
action on healthy first Home. The exact product/release/channel picker remains on Installations
after a copy exists and for relevant repair/recovery navigation. Import entry points share
one styled operation that performs static inspection, configured-default/current-launcher Java
validation, automatic product/version naming, and atomic registration. Only the folder chooser
precedes it; no separate name, confirmation, or completion dialog is shown. The locked import
fills only still-unset preferences for products it contains;
later/concurrent imports do not replace explicit choices. Imported records contribute their
statically detected products to Home's union. Imported records
are launch-only and have no receipt/channel provenance. Logs are in Settings. `GuiScale` keeps
custom metrics in logical coordinates while Java handles per-monitor device DPI. See
[first-launch presentation](first-launch-ui.md). Artwork loading failures are reported without
disabling onboarding or treating a registry error as empty.

If the selected folder cannot be inspected as a MegaMek suite installation, the operation surface
shows one plain instruction to choose the main MegaMek, MekHQ, or MegaMekLab installation folder.
This expected validation state offers only **Close**: it does not expose raw layout/path details,
developer diagnostics, or a secondary logging warning. Local diagnostics remain available through
Settings when recording succeeds.

Ready quick-install actions pass the selected cached `QuickInstallOption` to an off-EDT planner.
That planner freshly captures destination and registry/default state but does not read Settings or
perform a current-record lookup. Confirmation opens with the shared Home
status cleared. Cancel, Escape, window close, local retry, and Change location preserve the cached
labels and readiness. Before transfer or parent creation, the backend revalidates the captured
record and its references, including release/asset IDs, tag, name, size, SHA-256, and URL.
It never follows a newer current record for that quote; exact-target drift fails for fresh consent.

Managed Home uses the same top-art/bottom-deck composition, centered cover crop, dark palette, and
compact vertical scrolling as first launch. It has no duplicate launcher header/footer, left-side
art rail, raw registry path, or permanently reserved empty region. The deck contains the optional
process-local notice, application launch row, aggregate update state, and compact
Installations/Settings navigation. Once any program is installed, the launch row ends with an
**Open MekBay** control: MekBay is the suite's web force builder, so it has the launch controls'
look with a **Web app** detail line instead of a version, no alternatives arrow, and opens
https://mekbay.com/ in the browser. The empty first-launch screen does not show it. Columns
shrink to the widest control's natural width before wrapping. Three controls go from one row
to two columns to one column; four controls wrap as a 2x2 grid, never three plus one. Each
column is capped at about 380 px (scaled), so a single
launch control stays centered at a button size instead of spanning the window. Deck height is measured from the incoming width before
laying out the responsive controls, including transitions back to a wider window. All row-size
requirements use that same width before grid layout. Launch controls
retain their minimum heights, with navigation visible without scrolling when the deck fits;
smaller viewports scroll rather than compressing the controls. Each primary passes its preferred
exact record/product to the existing launch backend. Its arrow lists the other matching records in registry order as
**name · observed version** plus already-held status. Menu construction performs no filesystem or
network read on the EDT. The list opens in its own native popup window, below the control or above it
when the screen has no room below, under a caps **Other
installations** header, is at least as wide as the control with both right edges aligned, and
shows each row as the sentence-case name over a muted version/status line; the row's text and
accessible name remain the full label. A row never persists a temporary target or falls back at click time.
Layout/recovery failures disable the affected primary. Missing saved Java does not. With no alternate, the arrow is absent
and unfocusable.

Primary and alternate clicks directly invoke launch for their captured record/product; the GUI
has no command/runtime confirmation and no finished dialog. `LauncherServices` still re-reads the
exact record and `ApplicationLauncher` still reinspects root/build/product, validates Java, and
acquires the root coordinator. After (and only after) BusyGate admission, the launch curtain closes
the window to a centre line and shows the **Launching MegaMek** card while the worker starts the
child; the frame is iconified only once the launch reports it is on screen (see
[launch-ready-contract.md](launch-ready-contract.md)), and never before the card has closed in and
shown briefly. An application that does not opt in to the ready signal counts as on screen once its
process starts; one that opts in is awaited for at most 30 seconds. A launch that ends before it
reports ready is never iconified. The frame stays alive for the full child lifetime so
the coordinator lease remains held. Exit zero reloads internal state but leaves an iconified frame
iconified with no foreground request; a frame that was never iconified opens from the line again.
Restoring an iconified frame opens it from the line. Nonzero exit or launch/start exception deiconifies, makes
the frame visible/front, opens the curtain, and shows the existing explicit error. BusyGate refusal
does not close the curtain and retains **Please wait**. No path disposes, exits, detaches, or uses a system tray.

The primary segment reads **Install latest** with a detail line carrying the validated version, for
example **MekHQ Core · 0.51.00.1** (accessible name **Install latest MekHQ Core (0.51.00.1)**). There is no separate caption. A single background
metadata-only snapshot discovers bounded complete records and validates the three Core
repository/channel targets, or all six when Experimental is shown. Repeated product release IDs
are cached within the attempt. The main label and menu labels update atomically only on the
current panel. Changing **Show Experimental game releases** discards the snapshot.
It never requests package bytes or writes state. Loading disables both install segments but not
other onboarding. Offline results show **Version unavailable** and every menu row disabled as
**(Unavailable)** plus the explicit Retry command. Partially available channels remain usable:
with Experimental shown, an Experimental-only bootstrap leaves the Core primary disabled and
Experimental rows enabled. Each disabled
choice carries a reason; explicit Retry can refresh partial snapshots. Stale components are never rebound.

The normal planner accepts only one explicit official `MEKHQ`, `MEGAMEK`, or `LAB` repository and
one explicit Core or Experimental channel. The default overload remains available to the
managed picker. First-launch primary/menu actions instead pass their fixed cached option to the
same backend. Planning is metadata-only and binds the requested repository/product set/channel, source
version/tag, full release/asset identity, product/channel-specific per-user destination, registry
and compatibility-default snapshot, and validated game Java. Its dedicated
map-style confirmation has no release, channel, Java, or editable update-setting picker. The
summary displays only the product/channel, validated version, actual programs, binary download
size, full selectable destination with **Change location**, and Cancel/Install actions. Parent
selection is followed by a styled folder-name dialog with a friendly preselected
`Program Channel (Version)` value, inline validation, Cancel/Escape behavior, and no separate
installation-name prompt. The friendly value is also the automatic registered name. There is no
passive update-behavior row or technical-details toggle/pane. Captured-current plans skip a second
current-target lookup; captured record/release revalidation plus the installer's expected-asset check still
reject release/asset ID, tag/name/URL/size/digest drift before binary transfer without retargeting. Java,
registry/default, receipt,
and state validation also remain backend requirements, with failures retained in operation logs.
At most four individually quoted real parents are created only after consent; the target itself
must remain wholly absent. Successful setup persists exact external Java, the exact planned
channel with check-on-open enabled, and the compatibility default only if empty, then returns the latest
record. The MekHQ package must contain exactly MegaMek, MekHQ, and MegaMekLab; standalone
repositories must contain only their actual product. No title fallback or mixed bundle can expose
extra Home launch actions. Any post-publication setup failure retains the valid/registered copy
and points to Installations repair rather than offering a download over that path.

For the exact ordinary GUI registry, normal destinations are
`%LOCALAPPDATA%\MegaMek\<product channel>` on Windows,
`~/Library/Application Support/MegaMek/<product channel>` on macOS, and
`${XDG_DATA_HOME:-~/.local/share}/MegaMek/<product channel>` on Linux. Missing or relative
`LOCALAPPDATA` is an explicit Windows placement error; macOS requires an absolute nonblank home;
Linux ignores relative `XDG_DATA_HOME` and uses the absolute-home fallback. These are
launcher-managed application payload/support-data directories, not `MegaMek Launcher.app` resources.
An explicit `gui --registry` path, even when supplied to an otherwise ordinary GUI launch, and
custom `LauncherServices` registries use
`<registry parent>/installations/<product channel>` for isolation. Destination selection performs
no migration or filesystem write.

A successful new install remembers its parent folder in launcher settings schema 6 and later
(`installParent`). Later suggestions place the new product/channel folder, with the usual numbered
sibling when taken, inside that parent while it is still a real, writable directory; a missing,
unwritable, or non-directory parent, or one reached through a link anywhere along its path, falls
back to the default above. Installing into the default parent stores no preference,
so the default keeps tracking the platform. Saving the folder is best effort and never fails a
completed install. When planning a suggested destination still fails for a reason other than Java,
the failure dialog offers **Change location** next to Cancel and Retry; it opens the same folder
and subfolder prompts as the confirmation, then replans the same product, channel, and release.

Installations contains import, exact-release download, independent per-application preference,
launcher removal, safe uninstall, location, channel/check, Update, and recovery actions on exact
cards. Merely viewing/focusing a card mutates nothing. **Install another version** defaults to
MekHQ/Core and uses token-colored content, list, viewport, labels, buttons, and
product/channel combos. The same combo class is used by the Game Java selector;
it retains native Swing popup, keyboard, selection, and accessibility behavior, and the look and
feel paints the field and arrow.

One top row contains, in order, styled **Product**, styled **Release type**, and styled
**Fetch releases** controls. It defaults to MekHQ/Core; there is no separate Browse mode. The
Release type select offers Experimental only when **Show Experimental game releases** is on. Above
the row, the dialog says **Core releases are recommended for most players. Choose Core if you want
to play the game.** When Experimental is offered it adds, in the warning color, **Experimental
releases are for testing. Features may break or be incomplete.**
One fetch performs bounded complete-record discovery and resolves the current record plus the
records needed for one selected-channel product-history page. Every resolved record requires
all three product references to validate. It never requests package bytes.

Results include the selected channel's current product and only that channel's record history,
newest four-part version first. No title, `prerelease`, or publication-date inference is allowed.
Page one contains the selected current identity exactly once. **Previous page**, a non-button **Page N**, **Next page**, and
**Install** share a stable footer. Previous is disabled on page one; Next follows the
record history's bounded may-have-next signal. Product or channel changes clear selection/results/page
controls and invalidate in-flight work. Page requests retain their exact product/channel snapshot
and discard stale or closed-dialog results. The reserved status line is blank after success and
shows only loading/errors.

Eligible rows, including older official assets without a published digest, read
**Program Channel (Version) — human binary size** with no Available or checksum suffix.
Ineligible rows are disabled and end only in **— Unavailable**; a sanitized accessible
description may retain the reason. **Install** is enabled only for an eligible exact row. It
suggests a `Program Channel (Version)` folder in the usual install parent and opens the same
confirmation as Home quick install, where **Change location** picks another folder; there is no
separate folder prompt first. Before
consent, every row is re-fetched by exact repository/tag through the normal planner with the
selected channel as the new copy's immutable track. It binds destination, registry/default,
product set, source, release, asset URL/name/size/optional published digest, and fixed channel,
then repeats its exact metadata check before transfer. A quoted digest cannot disappear or change;
quoted absence may become a valid digest at that refresh, or remain absent and use the SHA-256
computed from the one exact retained body. Unknown historical releases are not channel evidence.
The complete-suite records are summarized in [the CI and release channels notes](../ci_update.md).

Static inspection, registry writes, package metadata/download work, launch-time Java validation,
and child-process waiting run on background `SwingWorker`s, never the event-dispatch
thread. Ordinary actions are disabled during single-flight operations and restored after success
or failure. Launch waiting is an exception: after dispatch, manually restoring the minimized
window exposes launch controls for additional games. The per-root OS gate serializes each start
and mutation; a durable per-root ledger tracks every started child independently. Updates,
uninstalls, and recovery remain blocked while any tracked child is live, including children of
other launcher processes. Ambiguous starts require explicit close-all recovery.
The active operation dialog is exempt so its authoritative **Cancel** remains reachable. It uses a
compact map-style skin, logical `GuiScale` metrics, a clear typed phase, an honest accent
progress bar, and one concise nontechnical detail. Backend stream text is retained only in a
hidden bounded legacy capture; there is no visible log area or reserved blank space, and active
progress has no log/copy/Open Installations clutter. While that dialog is open, the underlying
Home/page shows no duplicate active-operation status text. Contextual actions are invisible while
disabled and can appear only in the failure state. Swing changes occur only on the event-dispatch
thread; network, hashing, extraction, planning, cleanup, persistent-log I/O, and log
listing/reading do not. Typed progress is coalesced at roughly 150 ms. Downloads paint percentage
only and put localized human-readable transferred/total sizes in the detail. Extraction is titled
**Extracting application files** and uses its typed processed-entry count as a localized
**N files processed** detail while its unknown total remains indeterminate. Other safe typed
details may be shown, but path/URL/digest-like values use a nontechnical phase fallback. The
phase, bar, and detail have only logical padding on the dialog background, not an inner framed
backplate. Cancel is a vector-painted dark secondary button with a custom whole-plate focus outline,
not an OS-white/focus artifact. The separate metadata-only
channel check described below does not take that gate.

Fresh install and update preparation are cancellable through metadata, download, verification,
extraction, and planning; prepared Update also permits cancellation while awaiting its second
consent. Fresh cancellation is atomically disabled before destination publication and stays
disabled through registry/receipt/channel finalization. Update cancellation is atomically disabled
before the real-update namespace/transaction is created. Recovery disables cancellation before
replay or cleanup. A stale/late request is denied by the backend context and cannot interrupt a
pooled worker. Accepted cancellation closes only the operation-owned pending response, checkpoints
local loops, performs exact temporary cleanup off the EDT, and reports **Cancelled** without
claiming rollback or 100% completion. The progress window then closes and exposes Home or the
current page with a concise cancelled status. Window close requests cancellation only while safe;
after cutoff Cancel is hidden and the same window explains why it must remain, without another
message dialog. Game processes are never killed.

Terminal typed events continue to reach persistent operation logs but are not rendered as a
transient **Finished / 100%** state. Success handlers first dispose progress. Normal-install
success returns directly to Home without a redundant readiness notice. Aggregate update status
uses the single top-left Home information area. There is no normal-install completion dialog and
no automatic launch. Failure transforms progress into
one compact surface with a concise sanitized summary, **Close**, and failure-only **View details**.
It does not also open the generic error dialog. A `PublishedInstallationException` additionally
reveals **Open Installations**; ordinary failures do not expose a generic Retry. Logging-storage
failure is a concise secondary warning and never masks or replaces the original outcome.

Existing-copy preparation performs no write. It statically inspects the chosen root and validates
the configured default game Java, or the exact launcher runtime when no default is saved. It does
not consult another record or `PATH`. Confirmation precedes registry parent
creation and mutation. Registration revalidates Java before finalization, then RegistryStore
re-inspects and compares the canonical root/layout while holding the registry lock and writes one
record with Java in one atomic replacement. Duplicate/overlap and changed/moved layouts fail
without a new record. No process is run under the registry lock.

A managed Home shows a concise fixed-channel/check status. The installer initializes that channel
once as part of verified fresh publication. Existing valid sidecars preserve their channel without
a read-time migration. Missing, corrupt, stale, or unavailable sidecars remain unconfigured and
launch-only; no tag, release title, prerelease flag, parity, or ordering is used to infer or assign
one. The direct checkbox writes only check-on-open after revalidating the exact record and sidecar
binding. A different channel always requires **Install another version** and a separate root.

Current-channel and exact-history new GUI installs, CLI installs, and successful adoptions
initialize check-on-open to true. There is no global gate or configurable new-install default,
and normal plans carry no Settings revision/check choice. Existing false remains false. Manual
selected-copy checks ignore the off switch. Eligible startup checks are bounded and serial in one
cancellable worker and do not enter the package gate or disable launch/page controls.
Results from a disposed window, changed record/fixed-track setting, or refreshed generation are
discarded. Failure is “Could not check,” never “Up to date.” Checks never apply or download
packages.

Home has no per-copy update controls or separate aggregate-status button. Per-card Update, Retry,
check preference, and managed pending recovery remain available where applicable. The Home Installations
button carries only the known update count and otherwise keeps its default label. Completion
updates that label in place and never replaces managed Home.

An available result displays verified installed tag, followed target, status, release-notes URL,
and full size. **Update to recommended release…** goes directly to that captured target and opens a
styled update consent showing the application name, current version, new version, and rounded
human-readable MB download size, and reminds the user to close MegaMek, MekHQ, and MegaMekLab. Its actions are
**Update** then **Cancel**, with Update as the default. This one consent authorizes the complete
attempt; Cancel, Escape, and window close fetch no package body. Before any package request the
backend rechecks the record, channel sidecar, fixed source, repository, tag, asset name, size, and
digest. Changed metadata is rejected for fresh consent; it cannot silently retarget. There is no
standalone GUI preview picker. Update computes the same read-only plan internally and proceeds to
Apply without another UI confirmation; it cannot change the channel.

Home determines update/preview availability from local registry, immutable receipt, and latest
current-provenance validation without startup network access. Missing, corrupt, stale, or
unsupported receipts disable **Update…** and **Uninstall…**.
A receipt-backed copy with a changed registered JAR can still preview (and report `SKIP`) while
launch remains disabled. Preview uses the receipt's fixed repository and explicit paged Fetch/Next
actions. Before downloading it confirms source, exact target, full byte size, temporary static
inspection, and read-only scope. Work runs off the EDT. Results show all decisions, counts,
protected paths, and excluded official paths; the Preview report itself has no Apply control.

**Update…** is a distinct, attempt-scoped workflow. After its one consent it downloads the exact
selected full package once, verifies/extracts it in a random owned workspace, and builds the same
read-only plan internally. Preparation completion does not interrupt progress with another consent
or expose the plan as a decision point. The worker immediately supplies the existing explicit
backend confirmation token, atomically claims that one-use handle, acquires the captured root's cross-process gate,
re-reads the captured record/receipt/current source, refreshes exact release metadata, re-verifies
the retained compressed size/SHA-256/file identity, safely re-extracts from those bytes, validates
the result against the pristine captured target inventory/inspection, replans fresh local files,
and applies only through `RealUpdateService`. The recommended route additionally refreshes the
channel source and preference under the gate. Drift fails with instructions to restart; it never
redownloads or retargets.

One background worker owns the prepared handle from the initial consent through Apply/discard.
Package transfer, hashing, extraction, planning, Apply, and potentially large cleanup stay off the
EDT. Cancellation and a late result after frame disposal discard the exact workspace until the
existing transaction cutoff makes cancellation unsafe. Concurrent close/Apply, reuse, another
facade, changed source/root binding, a live launch gate, or pending recovery fail closed. Clean
success disposes progress and silently reloads the current Installations page; pristine versus
preserved-override decisions do not create a completion dialog. If installation commit succeeds
but temporary-package cleanup fails, the existing styled progress surface remains visible with one
concise **Update complete — cleanup warning**, **Close**, and logs access, and says not to retry
Update. Apply failure retains the transaction journal/backups needed by recovery and does not let
package-cleanup failure replace the original cause.

Prepared data is process-local and valid for only the active attempt. It is not serialized, a
persistent/offline cache, resume state, or arbitrary path authority. A crash can leave its randomly
named temporary directory, but startup performs no broad deletion and no later attempt adopts it.
Standalone GUI Preview and CLI `preview-update` remain separate read-only workspaces and never offer
Apply; an unrelated CLI `apply-update` retains its own independent package transfer.

Every functional operation records a terminal structured local log in
`<registry-name>.launcher-logs/`. Generic displayed GUI failures, including Java/registration and
channel-check failures, are queued for the same storage without blocking error presentation on the
EDT. **View logs** is available from corrupt-registry recovery and Settings, including after
restart. Listing and reading are asynchronous and use a bounded plain `JTextArea`; there is no
arbitrary path field, automatic file opening, issue/project integration, upload, or telemetry.
Copying is explicit and uses the same sanitizer as persistence and viewing.

The default store retains at most 20 proven-owned closed JSON logs, each at most 1 MiB. A log binds
schema, operation UUID/time/type/phase/outcome, build version, bounded progress, and a readable
sanitized error/stack chain to the canonical registry path. Progress truncation is explicit and
never removes the terminal error/outcome. URL queries/fragments/userinfo, bearer/password/secret/
token values, command/environment dumps, and Jackson configuration-source snippets are removed
before persistence and copy. Home paths use `~`; other local absolute paths may remain and the
viewer instructs review before sharing.

The sidecar must be outside every registered or potential fresh root and receipt metadata. Existing
ancestors/directories/files are checked without following links/reparse points. Retention deletes
only strict-name files whose schema/header/registry binding matches; unknown files and links remain.
POSIX files are owner-only where supported; Windows uses inherited ACLs in the normal per-user
location and never elevates. Corrupt/unreadable registry placement or log I/O fails visibly without
creating an unsafe directory. Logging failure remains a warning and cannot replace an original
error, turn committed Apply into failure/cancellation, or affect root journals/backups.

**Recover interrupted update…** is rendered independently of successful application inspection
only when launcher-owned receipt provenance and local state report a pending update, so a
half-updated managed root remains recoverable without exposing recovery on an imported card.
Update, recovery,
registry I/O, downloads, hashing, and child waiting remain on the single-flight worker, not the EDT.
Current launcher-started games hold the same root gate for their entire lifetime. The confirmation
accurately states that externally/older-started applications cannot be universally detected.

## Imported-copy adoption

A true imported card says **Imported copy · Launch only** and has no update button. Its **More…**
menu offers **Enable updates…** in a final group after **Remove from launcher…**. It appears only
when receipt, current state, channel, adoption staging, and pending transaction are all absent,
the copy is not a legacy release, and its observed version is a plain dotted number (an optional
leading `v` is allowed). A suffixed build such as a nightly or snapshot, or an unreadable version,
can never match an official Core/Experimental release, so it is not offered. Managed,
managed-incomplete/corrupt, and recovery-pending cards never show it.

The compact first screen shows one **Program (Version)** line and a styled update-channel selector
with Core selected by default; Experimental is the only alternative and appears only when
**Show Experimental game releases** is on. **Continue** comes first and **Cancel** last, following
the dialog button rule; Escape cancels and Enter continues. No network
request occurs until Continue. Continue searches bounded GitHub release-list metadata for the
detected official repository and automatically prepares the copy only when one safe immutable tag
matches. Numeric dotted versions compare numerically (`0.50.7`, `0.50.07`, and `v0.50.07` are
equivalent), while component count and prerelease/build suffix remain identity-bearing. It first
compares the primary product's observed version with the available channels' current complete-record
targets. A selected-current identity is allowed, and an identity current only in the other channel
is rejected before package download.
An identity matching no current target remains historical/unknown and may use the selected fixed
channel in this legacy-ancestor adoption route, not in the normal record-only install browser.

Drafts and releases without exactly one eligible supported asset are ignored. Search is capped at
ten 50-entry pages and refuses a result if more history may exist at that bound. It does not infer
a historical channel from title or prerelease metadata, does not probe a guessed exact-tag URL,
and does not request package bytes. Preparation then re-fetches the selected exact tag and uses the
existing one-package verified path. If there are zero or multiple safe candidates, the bound is
reached, or metadata fails, the normal UI says only **We couldn’t find the matching official
version. This copy will remain launch-only.** and offers **Close** /
**Choose a different version…**. The latter alone opens the existing bounded paged
official-history chooser; rows use understandable versions and do not expose digest or repository
terminology. Technical causes are retained only in sanitized local diagnostics. All
metadata/package work runs in a worker under `BusyGate`, with exact record, selected channel,
dialog generation, and cancellation guards.

The typed opposite-current result replaces the progress surface before package download. Its accent
heading names **Use Core** or **Use Experimental for this installation**,
plain copy identifies the version's current canonical channel and confirms that no files changed,
and its only actions are a direct styled **Try Core** / **Try Experimental** retry and
**Close**. Retry uses the same record, suggestion, and dialog generation with the canonical
channel. It neither exposes logs/technical details nor mislabels a file-comparison failure as a
channel mismatch. When the canonical channel is Experimental and **Show Experimental game releases**
is off, there is no retry: the copy tells the player to turn the option on in Settings first,
**Close** is the only action, and adoption never prepares a channel that is not offered.
Both the channel-mismatch and ineligible result dialogs are fixed-size (not resizable),
retain their centered dark styling, default action and Escape-to-close behavior, and
offer no technical-details action. A disposed progress surface must not be updated again
after either result takes over.

Verification uses one styled progress surface and supports safe cancellation until publication.
Its three filesystem scans are distinguished as **Checking existing installation**,
**Checking official package**, and **Confirming installation has not changed**, with file counts.
The official scan hashes each file once and shares that immutable evidence between ownership and
full-tree comparison. The visible summary never lists paths, digests, or comparison counts. An
eligible result immediately proceeds to atomic metadata publication for the already-selected
channel without a second confirmation. This includes read-only reconstruction of sticky
case-only managed data/docs/licenses prefixes (with any modified-file history); excluded
`bin/*.bat` scripts remain outside managed ownership even when local bytes differ.
Case-only runtime paths and structural conflicts still block adoption. An ineligible result uses
the standard accent heading **Updates can't be enabled** and explains the
actual blocking category in plain language: version mismatch, a file/folder
conflict, or modified core application files. It confirms that no files changed, directs the user
toward a separate managed installation, and offers only **Close**. Detailed
exact/modified/missing/protected/unknown/conflict/case-prefix information remains bounded to local logs.
An ineligible verification stays in this result even if discarding its owned temporary
workspace reports a cleanup warning; only local diagnostics include that warning.

Final revalidation and publication remain in the same cancellable operation as verification and
reuse its progress surface and prepared immutable official evidence. Final revalidation is local:
under the root gate it rechecks registry, true-import, and pending state, then compares one fresh
local root snapshot with the prepared snapshot. It does not re-fetch metadata, re-hash the archive,
extract again, or rebuild official evidence. Cancellation remains available through that local
check, then becomes unavailable at the atomic metadata-publication barrier. Publication runs off
the event-dispatch thread without re-downloading or modifying the root.
Success refreshes the Installations page in place and automatically checks the newly managed copy,
so its current update availability is visible there. Failure keeps
launch available, displays one concise launch-only message, and links to logs. Closing or
cancelling before publication closes the opaque prepared handle and removes its owned workspace.
The fixed channel cannot be edited after success.

Tests should use a disposable `--registry`, fixture installation, fake `ReleaseTransport`, and fake
`ProcessRunner`; they must not download or launch a real game. The default `test` task runs
headless, retaining component/state assertions and the production automatic-check worker's
opt-in, eligibility, bounded selection, deduplication, cancellation, binding and EDT behavior.
Tests that need actual windows are tagged `native-gui` at method level in mixed classes and
run with `nativeGuiTest` in the independent advisory desktop workflow, not the release gate.
The advisory workflow uses shared read-only release verification to skip its desktop
matrix only on proven release-version-only main pushes. PRs, ordinary main changes,
manual runs and scheduled runs retain desktop tests; missing proof retains normal
validation and invalid proof fails visibly.
Missing display/all-skipped execution is not a successful advisory run.
Native smoke tests must dispose their own windows on the EDT.
Repeated native minimize/restore sequences, restoration after nonzero exit or start failure,
and overlapping game launches require manual desktop checks. Their combined multi-launch
test was removed after inconsistent macOS window-manager state assertions on unchanged code;
it must not be reinstated with retries or longer timeouts. Direct-launch routing,
alternate-copy selection and saved-preference preservation remain automated.
Tests that trigger background diagnostics must release and join their fixture's writer
before JUnit deletes the disposable registry directory. The preference-save failure
regression deliberately holds the real logger, checks that UI recovery remains responsive,
then verifies saved diagnostics and the terminal logging status before disposing its windows.
`SwingTestSupport.createWindow`
also disposes a fixture that finishes construction after its caller times out; ordinary EDT
read probes must never acquire that disposal behavior. Timeout failures retain thread stacks,
including the event-dispatch thread, for diagnosis instead of relying on larger time budgets.
