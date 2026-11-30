# Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
# SPDX-License-Identifier: GPL-3.0-or-later
"""Official launcher releases and read-only CI reuse checks; no write retries."""

import argparse
import base64
from dataclasses import dataclass
import hashlib
import io
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import zipfile
from urllib.parse import quote


REPOSITORY = "MegaMek/mm-launcher"
API = f"repos/{REPOSITORY}"
VERSION = re.compile(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)")
VERSION_DECLARATION = re.compile(r'^version[ \t]*=[ \t]*"([^"\r\n]+)"[ \t]*\r?$', re.MULTILINE)
RELEASE_BRANCH = re.compile(r"releases/((?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*))")
RELEASE_KINDS = ("experimental", "core", "cut-core")
INSTALLER_LIMIT = 300 * 1024 * 1024
PAGE_SIZE = 100
MAX_PAGES = 10
PROVENANCE_FILE = "launcher-release-provenance.json"
PROVENANCE_LIMIT = 16 * 1024
PROVENANCE_ARCHIVE_LIMIT = 64 * 1024
SIGNING_RECORD_LIMIT = 4096
RELEASE_RUN = re.compile(r"^Launcher-Release-Run: ([1-9][0-9]{0,19})$", re.MULTILINE)
INSTALLERS = (
    "windows-x64.msi", "linux-x64.deb", "linux-x64.rpm", "linux-x64-portable.tar.gz", "linux-x64.flatpak",
    "macos-intel.pkg", "macos-apple-silicon.pkg",
)
APPLE_PLATFORMS = ("macos-intel", "macos-apple-silicon")
WINDOWS_SIGNED_INSTALLERS = ("windows-x64.msi",)
GUID = r"[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"


class ReleaseError(Exception):
    pass


# Azure Artifact Signing; every value is an Actions variable, so moving to
# another identity or certificate profile never needs a code change.
@dataclass(frozen=True)
class SigningConfiguration:
    mode: str
    client_id: str = ""
    tenant_id: str = ""
    endpoint: str = ""
    account: str = ""
    profile: str = ""
    publisher: str = ""


def windows_publisher(value):
    if (not isinstance(value, str) or not 1 <= len(value) <= 200 or value != value.strip()
            or any(ord(char) < 32 or ord(char) == 127 for char in value)):
        raise ReleaseError("WINDOWS_SIGNING_PUBLISHER must be the certificate's exact subject common name")
    return value


def signing_configuration(environment):
    enabled = environment.get("LAUNCHER_SIGNING_ENABLED", "")
    if enabled in ("", "false"):
        return SigningConfiguration("unsigned")
    if enabled != "true":
        raise ReleaseError("LAUNCHER_SIGNING_ENABLED must be exactly true, false, or unset")
    values = {}
    for field, variable, pattern in (
            ("client_id", "AZURE_CLIENT_ID", GUID),
            ("tenant_id", "AZURE_TENANT_ID", GUID),
            ("endpoint", "AZURE_SIGNING_ENDPOINT", r"https://[a-z0-9]+\.codesigning\.azure\.net/?"),
            ("account", "AZURE_SIGNING_ACCOUNT", r"[A-Za-z][A-Za-z0-9-]{2,23}"),
            ("profile", "AZURE_SIGNING_PROFILE", r"[A-Za-z][A-Za-z0-9-]{2,99}")):
        value = environment.get(variable)
        if not isinstance(value, str) or not re.fullmatch(pattern, value):
            raise ReleaseError(f"{variable} is missing or invalid for enabled Windows signing")
        values[field] = value
    values["publisher"] = windows_publisher(environment.get("WINDOWS_SIGNING_PUBLISHER"))
    return SigningConfiguration("azure", **values)


def load_signing_record(path):
    if (path.is_symlink() or not path.is_file()
            or not 0 < path.stat().st_size <= SIGNING_RECORD_LIMIT):
        raise ReleaseError("Signing verification must be a bounded, nonempty regular JSON file")
    try:
        return json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=unique_json_object)
    except (UnicodeError, json.JSONDecodeError) as error:
        raise ReleaseError("Invalid signing verification JSON") from error


def verify_signing_record(record, version, commit, assets, publisher):
    expected_publisher = windows_publisher(publisher)
    names = [f"MegaMek-Launcher-{version}-{suffix}" for suffix in WINDOWS_SIGNED_INSTALLERS]
    fields = {"schema_version", "provider", "publisher", "issuer", "version", "commit",
              "signature_status", "timestamped", "files"}
    if (not isinstance(record, dict) or set(record) != fields
            or type(record.get("schema_version")) is not int or record["schema_version"] != 2
            or record.get("provider") != "azure-artifact-signing"
            or record.get("publisher") != expected_publisher
            or not isinstance(record.get("issuer"), str) or len(record["issuer"]) > 200
            or not record["issuer"].startswith("Microsoft ID Verified CS ")
            or record.get("version") != version or record.get("commit") != require_sha(commit)
            or record.get("signature_status") != "Valid" or record.get("timestamped") is not True
            or not isinstance(record.get("files"), list) or len(record["files"]) != len(names)):
        raise ReleaseError("Windows signing verification does not bind the approved publisher")
    for name, signed in zip(names, record["files"]):
        matches = [asset for asset in assets if asset.path.name == name]
        if (not isinstance(signed, dict) or set(signed) != {"name", "size", "sha256"} or len(matches) != 1
                or signed["name"] != name or type(signed["size"]) is not int
                or signed["size"] != matches[0].size or signed["sha256"] != matches[0].sha256):
            raise ReleaseError("Windows signing verification does not bind the final installer bytes")
    return record


def numeric_version(value):
    if not isinstance(value, str) or len(value) > 32 or not VERSION.fullmatch(value):
        raise ReleaseError("Version must be canonical major.minor.patch without a v prefix")
    parts = tuple(int(part) for part in value.split("."))
    if any(part > limit for part, limit in zip(parts, (255, 255, 65535))):
        raise ReleaseError("Version exceeds Windows Installer's 255.255.65535 limits")
    return parts


def apple_app_version(version):
    major, minor, patch = numeric_version(version)
    return f"{major + 1}.{minor}.{patch}"


def verify_apple_identity(team_id, identity):
    if (not isinstance(team_id, str) or not re.fullmatch(r"[A-Z0-9]{10}", team_id)
            or not isinstance(identity, str) or not 1 <= len(identity) <= 200
            or any(ord(char) < 32 or ord(char) == 127 for char in identity)
            or not identity.endswith(f" ({team_id})")
            or identity == f" ({team_id})"):
        raise ReleaseError("Apple signing requires the approved team ID and certificate user/team name")


def verify_apple_record(record, version, commit, assets, team_id, identity):
    verify_apple_identity(team_id, identity)
    fields = {"schema_version", "name", "version", "commit", "platform", "size", "sha256",
              "team_id", "identity", "notarization_id", "notarization_status", "timestamped",
              "hardened_runtime", "stapled", "gatekeeper_status"}
    if not isinstance(record, dict) or set(record) != fields or record.get("platform") not in APPLE_PLATFORMS:
        raise ReleaseError("Mac signing verification must identify the expected native platform")
    name = f"MegaMek-Launcher-{version}-{record['platform']}.pkg"
    matches = [asset for asset in assets if asset.path.name == name]
    if (len(matches) != 1 or type(record["schema_version"]) is not int or record["schema_version"] != 1
            or record["name"] != name or record["version"] != version
            or record["commit"] != require_sha(commit) or record["team_id"] != team_id
            or record["identity"] != identity or type(record["size"]) is not int
            or record["size"] != matches[0].size or record["sha256"] != matches[0].sha256
            or record["timestamped"] is not True or record["hardened_runtime"] is not True
            or record["stapled"] is not True or record["notarization_status"] != "Accepted"
            or record["gatekeeper_status"] != "accepted"
            or not isinstance(record["notarization_id"], str)
            or not re.fullmatch(r"[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}",
                                record["notarization_id"])):
        raise ReleaseError("Mac verification does not bind notarization, approved team and final PKG bytes")


def verify_apple_records(records, version, commit, assets, team_id, identity):
    if (not isinstance(records, list) or len(records) != 2
            or any(not isinstance(record, dict) for record in records)
            or any(record.get("platform") not in APPLE_PLATFORMS for record in records)
            or {record.get("platform") for record in records} != set(APPLE_PLATFORMS)):
        raise ReleaseError("Both Intel and Apple Silicon notarization records are required")
    for record in records:
        verify_apple_record(record, version, commit, assets, team_id, identity)


def load_apple_records(directory):
    if directory.is_symlink() or not directory.is_dir():
        raise ReleaseError("Apple verification must be a real directory")
    expected = {platform + ".json" for platform in APPLE_PLATFORMS}
    if {file.name for file in directory.iterdir()} != expected:
        raise ReleaseError("Apple verification must contain exactly the two native platform JSON files")
    return [load_signing_record(directory / (platform + ".json")) for platform in APPLE_PLATFORMS]


def source_version(root):
    content = (root / "build.gradle.kts").read_bytes().decode("utf-8")
    declarations = list(VERSION_DECLARATION.finditer(content))
    if len(declarations) != 1:
        raise ReleaseError("Expected exactly one version declaration in build.gradle.kts")
    return content, declarations[0]


def require_sha(value):
    if not isinstance(value, str) or not re.fullmatch(r"[0-9a-f]{40}", value):
        raise ReleaseError("Expected an exact source commit or tree SHA")
    return value


def version_line(version):
    major, minor, _ = numeric_version(version)
    return f"{major}.{minor}"


def dispatched_branch(environment):
    reference = environment.get("GITHUB_REF")
    branch = reference[len("refs/heads/"):] if isinstance(reference, str) and reference.startswith("refs/heads/") else None
    if branch == "main" or branch is not None and RELEASE_BRANCH.fullmatch(branch):
        return branch
    raise ReleaseError("Publication must be dispatched from main or a releases/<major.minor> Core branch")


def release_branch(kind, environment):
    if kind not in RELEASE_KINDS:
        raise ReleaseError("Release type must be experimental, core or cut-core")
    branch = dispatched_branch(environment)
    if kind == "core" and branch == "main":
        raise ReleaseError("Core releases are built from the newest releases/<major.minor> branch; run the "
                           "workflow from that branch, or choose cut-core to start a new Core line from main")
    if kind != "core" and branch != "main":
        raise ReleaseError(f"{kind} releases are dispatched from main, not {branch}")
    return branch


def validate_source(version, root, environment, expected_commit=None):
    numeric_version(version)
    if environment.get("GITHUB_REPOSITORY") != REPOSITORY:
        raise ReleaseError(f"Publication is restricted to {REPOSITORY}")
    branch = dispatched_branch(environment)
    dispatched = require_sha(environment.get("GITHUB_SHA"))
    commit = dispatched if expected_commit is None else require_sha(expected_commit)
    _, declaration = source_version(root)
    if declaration.group(1) != version:
        raise ReleaseError("Requested version must exactly match build.gradle.kts")
    if branch != "main" and branch != f"releases/{version_line(version)}":
        raise ReleaseError(f"{branch} must hold a {branch.removeprefix('releases/')}.x launcher version")
    return commit


def verify_checkout(root, commit):
    require_sha(commit)
    result = subprocess.run(["git", "-C", str(root), "rev-parse", "HEAD"],
                            capture_output=True, text=True, check=False)
    if result.returncode or result.stdout.strip() != commit:
        raise ReleaseError(f"Checkout must match the exact prepared commit: {result.stderr.strip()}")


def next_patch_version(value):
    major, minor, patch = numeric_version(value)
    candidate = f"{major}.{minor}.{patch + 1}"
    numeric_version(candidate)
    return candidate


def next_line_version(value):
    major, minor, _ = numeric_version(value)
    candidate = f"{major}.{minor + 1}.0"
    numeric_version(candidate)
    return candidate


@dataclass(frozen=True)
class ReleasePlan:
    """Every branch and version change one release makes, fixed before its first write."""
    kind: str
    version: str
    line: str
    prerelease: bool
    # The branch fast-forwarded to the release commit, if any.
    synchronized: str | None
    # The release branch created at the release commit, if any.
    created: str | None
    # The version main moves to afterwards, if any.
    next_main: str | None


def release_plan(kind, version):
    """Derives the whole release from its type and version. Preparation validates it before any write,
    and publication and finalization carry out this same plan instead of deriving anything new."""
    if kind not in RELEASE_KINDS:
        raise ReleaseError("Release type must be experimental, core or cut-core")
    line = version_line(version)
    if kind == "cut-core":
        try:
            following = next_line_version(version)
        except ReleaseError as error:
            raise ReleaseError(f"A Core cut of {version} cannot move main to the next line: {error}") from error
        return ReleasePlan(kind, version, line, False, None, f"releases/{line}", following)
    experimental = kind == "experimental"
    return ReleasePlan(kind, version, line, experimental,
                       "main" if experimental else f"releases/{line}", None, None)


class GitHub:
    def request(self, method, endpoint, data=None, file=None, missing_ok=False):
        command = ["gh", "api", "--include", "--method", method, endpoint]
        if data is not None:
            command += ["--input", "-"]
        if file is not None:
            command += ["--header", "Content-Type: application/octet-stream", "--input", str(file)]
        result = subprocess.run(command, input=json.dumps(data) if data is not None else None,
                                capture_output=True, text=True, check=False)
        headers, separator, body = result.stdout.partition("\n\n")
        status = re.match(r"HTTP/\S+\s+([0-9]{3})\b", headers)
        if not separator or status is None:
            raise ReleaseError(f"Invalid gh API response for {method} {endpoint}: {result.stderr.strip()}")
        code = int(status.group(1))
        if code == 404 and missing_ok:
            return None
        if result.returncode or not 200 <= code < 300:
            raise ReleaseError(f"GitHub {method} {endpoint} failed (HTTP {code}): {result.stderr.strip()}")
        try:
            return json.loads(body)
        except json.JSONDecodeError as error:
            raise ReleaseError(f"Invalid GitHub JSON for {method} {endpoint}") from error

    def download(self, endpoint):
        result = subprocess.run(["gh", "api", "--method", "GET", endpoint],
                                capture_output=True, check=False)
        if result.returncode:
            raise ReleaseError(f"GitHub artifact download failed: {result.stderr.decode('utf-8', errors='replace')}")
        if len(result.stdout) > PROVENANCE_ARCHIVE_LIMIT:
            raise ReleaseError("Release provenance archive exceeds limit")
        return result.stdout


def require_unused_version(github, version, experimental=False):
    """Checks the candidate against every release and returns the previous same-channel tag, if any."""
    candidate = numeric_version(version)
    for tag in (version, "v" + version):
        if github.request("GET", f"{API}/git/ref/tags/{tag}", missing_ok=True) is not None:
            raise ReleaseError(f"Tag {tag} already exists; never replace or reuse a release tag")
    previous = None
    for page in range(1, MAX_PAGES + 1):
        releases = github.request("GET", f"{API}/releases?per_page={PAGE_SIZE}&page={page}")
        if not isinstance(releases, list) or len(releases) > PAGE_SIZE:
            raise ReleaseError("Invalid GitHub release inventory")
        for release in releases:
            if not isinstance(release, dict):
                raise ReleaseError("Invalid GitHub release inventory entry")
            tag = release.get("tag_name")
            if tag in (version, "v" + version):
                raise ReleaseError(f"Release {tag} already exists, including drafts; inspect it manually")
            draft, prerelease = release.get("draft"), release.get("prerelease")
            if not isinstance(draft, bool) or not isinstance(prerelease, bool):
                raise ReleaseError("Release inventory is missing draft/prerelease state")
            stable = not draft and not prerelease
            try:
                existing = numeric_version(tag.removeprefix("v")) if isinstance(tag, str) else None
            except ReleaseError:
                existing = None
            if existing is None:
                if stable:
                    raise ReleaseError("Candidate must be newer than every published stable launcher release")
                continue
            if existing >= candidate:
                if stable:
                    raise ReleaseError("Candidate must be newer than every published stable launcher release")
                if experimental:
                    raise ReleaseError("Experimental candidate must be newer than every launcher release")
                if existing[:2] == candidate[:2]:
                    raise ReleaseError("Candidate must be newer than every release on its line, "
                                       "including drafts and prereleases")
            elif not draft and prerelease is experimental and (previous is None or existing > previous[0]):
                previous = (existing, tag)
        if len(releases) < PAGE_SIZE:
            return None if previous is None else previous[1]
    raise ReleaseError("Release inventory pagination bound reached; refusing partial discovery")


def verify_branch(reference, branch, commit):
    target = reference.get("object") if isinstance(reference, dict) else None
    if (not isinstance(reference, dict) or reference.get("ref") != f"refs/heads/{branch}"
            or not isinstance(target, dict) or target.get("type") != "commit"
            or target.get("sha") != commit):
        raise ReleaseError(f"{branch} changed since dispatch; inspect it and start a new release run")


def prepare_patch(github, root, environment, kind="core"):
    branch = release_branch(kind, environment)
    content, declaration = source_version(root)
    current = declaration.group(1)
    commit = validate_source(current, root, environment)
    candidate = next_patch_version(current)
    plan = release_plan(kind, candidate)
    if branch == "main":
        if github.request("GET", f"{API}/git/ref/heads/releases/{plan.line}", missing_ok=True) is not None:
            raise ReleaseError(f"releases/{plan.line} already exists, so main must move to the next line first; "
                               "finish the Core cut's finalization before releasing from main")
    require_unused_version(github, candidate, plan.prerelease)
    if plan.next_main is not None:
        # main's next line must be free, or no Experimental release could follow the cut.
        try:
            require_unused_version(github, plan.next_main, True)
        except ReleaseError as error:
            raise ReleaseError(f"A Core cut would move main to {plan.next_main}, but the release history "
                               f"already reaches it: {error}") from error
    verify_branch(github.request("GET", f"{API}/git/ref/heads/{branch}"), branch, commit)
    updated = content[:declaration.start(1)] + candidate + content[declaration.end(1):]
    return candidate, commit, content, updated


def tree_entries(tree):
    if (not isinstance(tree, dict) or tree.get("truncated") is not False
            or not isinstance(tree.get("tree"), list)):
        raise ReleaseError("Expected a complete Git tree")
    require_sha(tree.get("sha"))
    entries = {}
    for entry in tree["tree"]:
        if (not isinstance(entry, dict) or not isinstance(entry.get("path"), str)
                or not entry["path"] or entry["path"] in entries
                or not isinstance(entry.get("mode"), str)
                or entry.get("type") not in ("blob", "tree", "commit")):
            raise ReleaseError("Malformed or duplicated Git tree entry")
        entries[entry["path"]] = (entry["mode"], entry["type"], require_sha(entry.get("sha")))
    return entries


def blob_sha(content):
    data = content.encode("utf-8")
    return hashlib.sha1(f"blob {len(data)}\0".encode("ascii") + data).hexdigest()


def version_commit(github, parent, original, updated, message):
    source = github.request("GET", f"{API}/git/commits/{parent}")
    if not isinstance(source, dict) or source.get("sha") != parent or not isinstance(source.get("tree"), dict):
        raise ReleaseError("Dispatched source commit identity changed")
    base_tree = require_sha(source["tree"].get("sha"))
    tree = github.request("GET", f"{API}/git/trees/{base_tree}")
    entries = tree_entries(tree)
    if tree["sha"] != base_tree or entries.get("build.gradle.kts") != ("100644", "blob", blob_sha(original)):
        raise ReleaseError("Version source does not match the dispatched Git tree")

    changed = github.request("POST", f"{API}/git/trees", {
        "base_tree": base_tree,
        "tree": [{"path": "build.gradle.kts", "mode": "100644", "type": "blob", "content": updated}],
    })
    if not isinstance(changed, dict):
        raise ReleaseError("GitHub did not return the version-bump tree")
    changed_sha = require_sha(changed.get("sha"))
    verified = github.request("GET", f"{API}/git/trees/{changed_sha}")
    expected = {**entries, "build.gradle.kts": ("100644", "blob", blob_sha(updated))}
    if tree_entries(verified) != expected or verified["sha"] != changed_sha or changed_sha == base_tree:
        raise ReleaseError("Version bump must change only the version file in the source tree")
    commit = github.request("POST", f"{API}/git/commits", {
        "message": message, "tree": changed_sha, "parents": [parent],
    })
    if (not isinstance(commit, dict) or not isinstance(commit.get("tree"), dict)
            or commit["tree"].get("sha") != changed_sha
            or not isinstance(commit.get("parents"), list)
            or len(commit["parents"]) != 1 or not isinstance(commit["parents"][0], dict)
            or commit["parents"][0].get("sha") != parent):
        raise ReleaseError("Version bump commit must have the exact source tree and dispatched parent")
    bumped = require_sha(commit.get("sha"))
    if bumped == parent:
        raise ReleaseError("Version bump did not create a new commit")
    return bumped


def prepare_candidate(github, root, environment, kind="core"):
    run = environment.get("GITHUB_RUN_ID")
    if not isinstance(run, str) or not re.fullmatch("[1-9][0-9]{0,19}", run):
        raise ReleaseError("Candidate preparation requires the exact positive workflow run ID")
    version, base, original, updated = prepare_patch(github, root, environment, kind)
    bumped = version_commit(github, base, original, updated,
                            f"Prepare launcher release candidate {version}\n\n"
                            f"Launcher-Release-Run: {run}\n"
                            "Co-authored-by: Copilot <223556219+Copilot@users.noreply.github.com>")
    candidate_ref = f"refs/heads/release-candidates/{version}/{run}"
    reference = github.request("POST", f"{API}/git/refs", {"ref": candidate_ref, "sha": bumped})
    if (not isinstance(reference, dict) or reference.get("ref") != candidate_ref
            or not isinstance(reference.get("object"), dict)
            or reference["object"].get("type") != "commit" or reference["object"].get("sha") != bumped):
        raise ReleaseError("Candidate branch does not bind the exact version-only commit")
    return version, bumped, base


def verify_candidate(github, version, commit, base, step=next_patch_version):
    """Checks that commit changes only base's version literal, by the given step, and returns the new file."""
    numeric_version(version)
    require_sha(commit)
    require_sha(base)
    candidate = github.request("GET", f"{API}/git/commits/{commit}")
    original = github.request("GET", f"{API}/git/commits/{base}")
    if (not isinstance(candidate, dict) or candidate.get("sha") != commit
            or not isinstance(candidate.get("parents"), list) or len(candidate["parents"]) != 1
            or not isinstance(candidate["parents"][0], dict) or candidate["parents"][0].get("sha") != base
            or not isinstance(original, dict) or original.get("sha") != base):
        raise ReleaseError("Candidate must have exactly the captured base commit as its parent")
    trees = []
    for item in (original, candidate):
        if not isinstance(item.get("tree"), dict):
            raise ReleaseError("Candidate commit has no Git tree")
        tree_sha = require_sha(item["tree"].get("sha"))
        tree = github.request("GET", f"{API}/git/trees/{tree_sha}")
        if not isinstance(tree, dict) or tree.get("sha") != tree_sha:
            raise ReleaseError("Candidate Git tree identity changed")
        trees.append(tree_entries(tree))
    entry = trees[0].get("build.gradle.kts")
    if entry is None or entry[:2] != ("100644", "blob"):
        raise ReleaseError("Candidate base has no regular version source")
    blob = github.request("GET", f"{API}/git/blobs/{entry[2]}")
    if (not isinstance(blob, dict) or blob.get("sha") != entry[2]
            or blob.get("encoding") != "base64" or not isinstance(blob.get("content"), str)):
        raise ReleaseError("Cannot verify candidate base version bytes")
    try:
        content = base64.b64decode(blob["content"].replace("\n", ""), validate=True).decode("utf-8")
    except (ValueError, UnicodeError) as error:
        raise ReleaseError("Malformed candidate base version blob") from error
    declarations = list(VERSION_DECLARATION.finditer(content))
    if blob_sha(content) != entry[2] or len(declarations) != 1:
        raise ReleaseError("Candidate base version blob does not match its Git tree")
    declaration = declarations[0]
    if step(declaration.group(1)) != version:
        raise ReleaseError("Candidate must increment exactly one patch from its base"
                           if step is next_patch_version else
                           "Version commit does not move to the expected launcher version")
    updated = content[:declaration.start(1)] + version + content[declaration.end(1):]
    expected = {**trees[0], "build.gradle.kts": ("100644", "blob", blob_sha(updated))}
    if trees[1] != expected:
        raise ReleaseError("Candidate must change only the exact version literal")
    return updated


def fast_forward(github, branch, base, commit):
    reference = github.request("GET", f"{API}/git/ref/heads/{branch}")
    if (isinstance(reference, dict) and isinstance(reference.get("object"), dict)
            and reference["object"].get("sha") == commit):
        verify_branch(reference, branch, commit)
        return False
    verify_branch(reference, branch, base)
    reference = github.request("PATCH", f"{API}/git/refs/heads/{branch}",
                               {"sha": commit, "force": False})
    verify_branch(reference, branch, commit)
    return True


def create_release_branch(github, line, commit):
    branch = f"releases/{line}"
    reference = github.request("GET", f"{API}/git/ref/heads/{branch}", missing_ok=True)
    if reference is None:
        reference = github.request("POST", f"{API}/git/refs", {"ref": f"refs/heads/{branch}", "sha": commit})
    verify_branch(reference, branch, commit)


def start_next_line(github, plan, commit, base, content):
    version, following = plan.version, plan.next_main
    reference = github.request("GET", f"{API}/git/ref/heads/main")
    head = reference.get("object") if isinstance(reference, dict) else None
    head = head.get("sha") if isinstance(head, dict) else None
    if head != base:
        try:
            verify_candidate(github, following, require_sha(head), commit, next_line_version)
        except ReleaseError as error:
            raise ReleaseError("main is neither the captured base nor this cut's next-line commit") from error
        verify_branch(reference, "main", head)
        return following, False
    declarations = list(VERSION_DECLARATION.finditer(content))
    if len(declarations) != 1:
        raise ReleaseError("Expected exactly one version declaration in build.gradle.kts")
    declaration = declarations[0]
    updated = content[:declaration.start(1)] + following + content[declaration.end(1):]
    bumped = version_commit(github, commit, content, updated,
                            f"Start launcher {version_line(following)} development after cutting Core "
                            f"{version_line(version)}\n\n"
                            "Co-authored-by: Copilot <223556219+Copilot@users.noreply.github.com>")
    reference = github.request("PATCH", f"{API}/git/refs/heads/main", {"sha": bumped, "force": False})
    verify_branch(reference, "main", bumped)
    return following, True


def finalize_release(github, version, commit, base, assets, kind="core"):
    try:
        plan = release_plan(kind, version)
        content = verify_candidate(github, version, commit, base)
        published = github.request("GET", f"{API}/releases/tags/v{version}")
        identifier = verify_release(published, assets, version, False, prerelease=plan.prerelease)
        identities = {item["name"]: item["id"] for item in published["assets"]}
        verify_tag(github.request("GET", f"{API}/git/ref/tags/v{version}"), version, commit)
        if not plan.prerelease and verify_release(github.request("GET", f"{API}/releases/latest"),
                                                  assets, version, False, identities) != identifier:
            raise ReleaseError("Candidate is not the confirmed latest stable release")
        if plan.created is not None:
            create_release_branch(github, plan.line, commit)
            following, moved = start_next_line(github, plan, commit, base, content)
            summary = (f"created {plan.created} at {commit} and "
                       f"{'moved main to' if moved else 'confirmed main at'} launcher {following}")
        else:
            branch = plan.synchronized
            if fast_forward(github, branch, base, commit):
                summary = f"synchronized {branch} to {commit}"
            else:
                summary = f"{branch} is already synchronized at {commit}"
    except ReleaseError as error:
        raise ReleaseError(f"Version synchronization pending for {version}: {error}. "
                           "Inspect the public release and its branches; resume finalization only, "
                           "never republish or force-update a branch") from error
    print(f"Published launcher {version}; {summary}")


@dataclass(frozen=True)
class Asset:
    path: Path
    size: int
    sha256: str


def digest(path):
    sha = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            sha.update(chunk)
    return sha.hexdigest()


def validate_files(directory, version):
    numeric_version(version)
    names = [f"MegaMek-Launcher-{version}-{suffix}" for suffix in INSTALLERS]
    expected = set(names + [name + ".sha256" for name in names])
    if directory.is_symlink() or not directory.is_dir():
        raise ReleaseError("Installer artifacts must be in a real directory")
    files = list(directory.iterdir())
    if {file.name for file in files} != expected or len(files) != len(expected):
        raise ReleaseError(f"Expected exactly {len(INSTALLERS)} release packages and their "
                           f"{len(INSTALLERS)} checksum files")
    assets = []
    for name in names:
        file = directory / name
        checksum = directory / (name + ".sha256")
        for path in (file, checksum):
            if path.is_symlink() or not path.is_file() or path.stat().st_size <= 0:
                raise ReleaseError(f"Expected a nonempty regular file: {path.name}")
        if file.stat().st_size > INSTALLER_LIMIT:
            raise ReleaseError("Installer exceeds the launcher's 300 MiB self-update limit")
        if checksum.stat().st_size > 512:
            raise ReleaseError(f"Checksum file exceeds limit: {checksum.name}")
        sha = digest(file)
        if checksum.read_text(encoding="ascii").strip() != f"{sha}  {name}":
            raise ReleaseError(f"Checksum mismatch: {name}")
        assets.append(Asset(file, file.stat().st_size, sha))
        assets.append(Asset(checksum, checksum.stat().st_size, digest(checksum)))
    return assets


def positive_id(value):
    return type(value) is int and value > 0


def verify_asset(metadata, asset, version, draft_release_url=None):
    if not isinstance(metadata, dict) or not positive_id(metadata.get("id")):
        raise ReleaseError("Uploaded asset has no immutable positive ID")
    url = f"https://github.com/{REPOSITORY}/releases/download/v{version}/{asset.path.name}"
    urls = [url]
    if isinstance(draft_release_url, str):
        match = re.fullmatch(
            re.escape(f"https://github.com/{REPOSITORY}/releases/tag/") +
            r"(untagged-[0-9a-f]+)", draft_release_url)
        if match:
            urls.append(f"https://github.com/{REPOSITORY}/releases/download/"
                        f"{match.group(1)}/{asset.path.name}")
    if (metadata.get("name") != asset.path.name or type(metadata.get("size")) is not int
            or metadata["size"] != asset.size or metadata.get("state") != "uploaded"
            or metadata.get("digest") != "sha256:" + asset.sha256
            or metadata.get("browser_download_url") not in urls):
        raise ReleaseError(f"Uploaded asset identity/size/state/SHA-256 mismatch: {asset.path.name}")
    return metadata["id"]


def verify_release(release, assets, version, draft, identities=None, prerelease=False):
    if (not isinstance(release, dict) or not positive_id(release.get("id"))
            or release.get("tag_name") != "v" + version
            or release.get("draft") is not draft or release.get("prerelease") is not prerelease):
        raise ReleaseError("Release identity or publication state does not match the request")
    metadata = release.get("assets")
    if not isinstance(metadata, list) or len(metadata) != len(assets):
        raise ReleaseError("Release does not contain the complete asset set")
    by_name = {}
    ids = set()
    for item in metadata:
        if not isinstance(item, dict) or not isinstance(item.get("name"), str) or item["name"] in by_name:
            raise ReleaseError("Duplicate or malformed release assets")
        by_name[item["name"]] = item
    for asset in assets:
        identifier = verify_asset(by_name.get(asset.path.name), asset, version,
                                  release.get("html_url") if draft else None)
        if identifier in ids or identities is not None and identities.get(asset.path.name) != identifier:
            raise ReleaseError("Release asset IDs were duplicated or changed")
        ids.add(identifier)
    return release["id"]


def verify_tag(reference, version, commit):
    target = reference.get("object") if isinstance(reference, dict) else None
    if (not isinstance(reference, dict) or reference.get("ref") != "refs/tags/v" + version
            or not isinstance(target, dict) or target.get("type") != "commit"
            or target.get("sha") != commit):
        raise ReleaseError("Release tag does not bind the exact tested source commit")

def release_run_identity(environment):
    values = [environment.get(key) for key in ("GITHUB_RUN_ID", "GITHUB_RUN_ATTEMPT")]
    if any(not isinstance(value, str) or not re.fullmatch(r"[1-9][0-9]{0,19}", value)
           for value in values):
        raise ReleaseError("Release provenance requires an exact run ID and attempt")
    return tuple(int(value) for value in values)


def record_publication(github, version, commit, assets, environment, destination,
                       signing_record=None, publisher=None, apple_records=None,
                       apple_team_id=None, apple_identity=None, kind="core"):
    experimental = kind == "experimental"
    if signing_record is not None or publisher is not None:
        verify_signing_record(signing_record, version, commit, assets, publisher)
    if apple_records is not None:
        verify_apple_records(apple_records, version, commit, assets, apple_team_id, apple_identity)
    run_id, attempt = release_run_identity(environment)
    published = github.request("GET", f"{API}/releases/tags/v{version}")
    identifier = verify_release(published, assets, version, False, prerelease=experimental)
    identities = {item["name"]: item["id"] for item in published["assets"]}
    verify_tag(github.request("GET", f"{API}/git/ref/tags/v{version}"), version, commit)
    if not experimental and verify_release(github.request("GET", f"{API}/releases/latest"),
                                           assets, version, False, identities) != identifier:
        raise ReleaseError("Cannot record provenance for an unconfirmed latest stable release")
    record = {"schema_version": 1, "repository": REPOSITORY, "version": version,
              "commit": commit, "run_id": run_id, "run_attempt": attempt,
              "release_id": identifier,
              "assets": [{"name": asset.path.name, "id": identities[asset.path.name],
                          "size": asset.size, "sha256": asset.sha256} for asset in assets]}
    if signing_record is not None:
        record["windows_signing"] = signing_record
    if apple_records is not None:
        record["apple_signing"] = apple_records
    content = json.dumps(record, sort_keys=True).encode("utf-8")
    if len(content) > PROVENANCE_LIMIT:
        raise ReleaseError("Release provenance record exceeds limit")
    destination.parent.mkdir(parents=True, exist_ok=True)
    with destination.open("xb") as output:
        output.write(content)


def unique_json_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ReleaseError("Duplicate release provenance JSON field")
        result[key] = value
    return result


def retained_publication(github, run_id, attempt, base, branch="main"):
    name = f"launcher-release-provenance-{run_id}-{attempt}"
    artifacts = {}
    for page in range(1, MAX_PAGES + 1):
        result = github.request("GET", f"{API}/actions/runs/{run_id}/artifacts"
                                f"?per_page={PAGE_SIZE}&page={page}")
        if (not isinstance(result, dict) or not isinstance(result.get("artifacts"), list)
                or len(result["artifacts"]) > PAGE_SIZE or type(result.get("total_count")) is not int):
            raise ReleaseError("Invalid release-artifact inventory")
        for artifact in result["artifacts"]:
            if (not isinstance(artifact, dict) or not positive_id(artifact.get("id"))
                    or artifact["id"] in artifacts or not isinstance(artifact.get("name"), str)):
                raise ReleaseError("Duplicated or malformed release artifacts")
            artifacts[artifact["id"]] = artifact
        if len(artifacts) == result["total_count"]:
            break
        if len(result["artifacts"]) < PAGE_SIZE:
            raise ReleaseError("Incomplete release-artifact inventory")
    else:
        raise ReleaseError("Release-artifact pagination bound reached")
    matches = [artifact for artifact in artifacts.values() if artifact["name"] == name]
    if not matches:
        return None
    if len(matches) != 1:
        raise ReleaseError("Release provenance artifact name is not unique")
    artifact = matches[0]
    workflow = artifact.get("workflow_run")
    if (type(artifact.get("expired")) is not bool
            or not isinstance(workflow, dict) or workflow.get("id") != run_id
            or workflow.get("head_sha") != base or workflow.get("head_branch") != branch):
        raise ReleaseError("Release provenance artifact has mismatched run identity")
    if artifact["expired"]:
        return None
    if (type(artifact.get("size_in_bytes")) is not int
            or not 0 < artifact["size_in_bytes"] <= PROVENANCE_ARCHIVE_LIMIT
            or not isinstance(artifact.get("digest"), str)
            or not re.fullmatch(r"sha256:[0-9a-f]{64}", artifact["digest"])):
        raise ReleaseError("Release provenance artifact size or digest is invalid")
    content = github.download(f"{API}/actions/artifacts/{artifact['id']}/zip")
    if (len(content) > PROVENANCE_ARCHIVE_LIMIT
            or hashlib.sha256(content).hexdigest() != artifact["digest"][7:]):
        raise ReleaseError("Release provenance artifact digest or size mismatch")
    try:
        with zipfile.ZipFile(io.BytesIO(content)) as archive:
            entries = archive.infolist()
            if (len(entries) != 1 or entries[0].filename != PROVENANCE_FILE
                    or not 0 < entries[0].file_size <= PROVENANCE_LIMIT
                    or entries[0].flag_bits & 1
                    or entries[0].compress_type not in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED)):
                raise ReleaseError("Release provenance archive must contain only the bounded JSON record")
            return json.loads(archive.read(entries[0]).decode("utf-8"),
                              object_pairs_hook=unique_json_object)
    except (zipfile.BadZipFile, UnicodeError, json.JSONDecodeError) as error:
        raise ReleaseError("Invalid release provenance archive or JSON") from error


def verified_release_push(github, root, environment):
    reference = environment.get("GITHUB_REF")
    pushed = reference[len("refs/heads/"):] if isinstance(reference, str) and reference.startswith("refs/heads/") else None
    if (environment.get("GITHUB_EVENT_NAME") != "push"
            or environment.get("GITHUB_REPOSITORY") != REPOSITORY
            or not (pushed == "main" or pushed is not None and RELEASE_BRANCH.fullmatch(pushed))
            or environment.get("CI_SOURCE_COMMIT")):
        return False, "PRs, manual/scheduled runs, forks and reusable release builds keep normal validation."
    commit = require_sha(environment.get("GITHUB_SHA"))
    verify_checkout(root, commit)
    candidate = github.request("GET", f"{API}/git/commits/{commit}")
    if (not isinstance(candidate, dict) or candidate.get("sha") != commit
            or not isinstance(candidate.get("message"), str)):
        raise ReleaseError("Cannot inspect the exact pushed commit")
    runs = RELEASE_RUN.findall(candidate["message"])
    if len(runs) != 1:
        return False, "Ordinary main change; no unique release-run provenance."
    _, declaration = source_version(root)
    version = declaration.group(1)
    numeric_version(version)
    published = github.request("GET", f"{API}/releases/tags/v{version}", missing_ok=True)
    if published is None:
        return False, "Candidate has not been published; normal validation is required."
    if (not isinstance(published, dict) or not isinstance(published.get("draft"), bool)
            or not isinstance(published.get("prerelease"), bool)):
        raise ReleaseError("Cannot determine the candidate release's publication state")
    if published["draft"]:
        return False, "A draft is not a verified published release."
    reference = github.request("GET", f"{API}/git/ref/tags/v{version}")
    target = reference.get("object") if isinstance(reference, dict) else None
    if not isinstance(target, dict):
        raise ReleaseError("Cannot inspect the published release tag")
    if target.get("sha") != commit or target.get("type") != "commit":
        return False, "This push is not the exact published candidate."
    verify_tag(reference, version, commit)
    parents = candidate.get("parents")
    if not isinstance(parents, list) or len(parents) != 1 or not isinstance(parents[0], dict):
        raise ReleaseError("Release candidate must have exactly one captured base")
    base = require_sha(parents[0].get("sha"))
    verify_candidate(github, version, commit, base)
    run_id = int(runs[0])
    branch = f"refs/heads/release-candidates/{version}/{run_id}"
    reference = github.request("GET", f"{API}/git/ref/heads/release-candidates/{version}/{run_id}")
    if (not isinstance(reference, dict) or reference.get("ref") != branch
            or not isinstance(reference.get("object"), dict)
            or reference["object"].get("type") != "commit" or reference["object"].get("sha") != commit):
        raise ReleaseError("Release-run branch does not bind this exact candidate")
    run = github.request("GET", f"{API}/actions/runs/{run_id}")
    # Experimental and Cut Core runs start from main; Core hotfix runs start from their release branch.
    if (not isinstance(run, dict) or not positive_id(run.get("id")) or run.get("id") != run_id
            or run.get("event") != "workflow_dispatch" or run.get("head_branch") not in ("main", pushed)
            or run.get("head_sha") != base or run.get("path") != ".github/workflows/launcher-release.yml"
            or not isinstance(run.get("repository"), dict)
            or run["repository"].get("full_name") != REPOSITORY):
        raise ReleaseError("Candidate provenance is not the official release workflow at its captured base")
    names = {"prepare", "publish", "installers / Release tooling contracts",
             "installers / Flatpak bundle - linux-x64"}
    names.update(f"installers / Native installers - {platform}"
                 for platform in ("windows-x64", "linux-x64", "macos-intel", "macos-apple-silicon"))
    jobs = {}
    for page in range(1, MAX_PAGES + 1):
        result = github.request("GET", f"{API}/actions/runs/{run_id}/jobs"
                                f"?filter=latest&per_page={PAGE_SIZE}&page={page}")
        if (not isinstance(result, dict) or not isinstance(result.get("jobs"), list)
                or len(result["jobs"]) > PAGE_SIZE or type(result.get("total_count")) is not int):
            raise ReleaseError("Invalid release-job inventory")
        for job in result["jobs"]:
            if (not isinstance(job, dict) or not isinstance(job.get("name"), str)
                    or job["name"] in jobs or not positive_id(job.get("run_id"))
                    or job.get("run_id") != run_id or job.get("head_sha") != base):
                raise ReleaseError("Release jobs have duplicated or mismatched provenance")
            jobs[job["name"]] = job
        if len(jobs) == result["total_count"]:
            break
        if len(result["jobs"]) < PAGE_SIZE:
            raise ReleaseError("Incomplete release-job inventory")
    else:
        raise ReleaseError("Release-job pagination bound reached")
    if not names.issubset(jobs) or any(jobs[name].get("status") != "completed"
                                     or jobs[name].get("conclusion") != "success" for name in names):
        return False, "Release build/test/publication success is not confirmed; running normal checks."
    attempt = jobs["publish"].get("run_attempt")
    if not positive_id(attempt):
        raise ReleaseError("Cannot identify the successful publication attempt")
    record = retained_publication(github, run_id, attempt, base, run["head_branch"])
    if record is None:
        return False, "Original publication provenance is missing or expired; running normal checks."
    if (not isinstance(record, dict) or type(record.get("schema_version")) is not int
            or record["schema_version"] != 1 or record.get("repository") != REPOSITORY
            or record.get("version") != version or record.get("commit") != commit
            or not positive_id(record.get("run_id")) or record["run_id"] != run_id
            or not positive_id(record.get("run_attempt")) or record["run_attempt"] != attempt
            or not positive_id(record.get("release_id"))
            or not isinstance(record.get("assets"), list) or len(record["assets"]) != 2 * len(INSTALLERS)):
        raise ReleaseError("Retained publication record has mismatched provenance")
    expected_names = {f"MegaMek-Launcher-{version}-{suffix}{checksum}"
                      for suffix in INSTALLERS for checksum in ("", ".sha256")}
    assets = []
    identities = {}
    for item in record["assets"]:
        if (not isinstance(item, dict) or not isinstance(item.get("name"), str)
                or item["name"] not in expected_names
                or item["name"] in identities or not positive_id(item.get("id"))
                or type(item.get("size")) is not int or item["size"] <= 0
                or not isinstance(item.get("sha256"), str)
                or not re.fullmatch(r"[0-9a-f]{64}", item["sha256"])):
            raise ReleaseError("Retained publication asset metadata is incomplete or malformed")
        if item["name"].endswith((".msi", ".deb", ".rpm", ".pkg")) and item["size"] > INSTALLER_LIMIT:
            raise ReleaseError("Published installer exceeds the updater size limit")
        assets.append(Asset(Path(item["name"]), item["size"], item["sha256"]))
        identities[item["name"]] = item["id"]
    if verify_release(published, assets, version, False, identities,
                      prerelease=published["prerelease"]) != record["release_id"]:
        raise ReleaseError("Published release ID changed from the original publication")
    if {asset.path.name for asset in assets} != expected_names:
        raise ReleaseError("Published release assets were duplicated or substituted")
    if "windows_signing" in record:
        signing = record["windows_signing"]
        publisher = signing.get("publisher") if isinstance(signing, dict) else None
        verify_signing_record(signing, version, commit, assets, publisher)
    if "apple_signing" in record:
        signing = record["apple_signing"]
        if not isinstance(signing, list) or not signing or not isinstance(signing[0], dict):
            raise ReleaseError("Invalid retained Apple signing verification")
        verify_apple_records(signing, version, commit, assets,
                             signing[0].get("team_id"), signing[0].get("identity"))
    return True, (f"Exact version-only candidate {commit} was built, tested and published by "
                  f"https://github.com/{REPOSITORY}/actions/runs/{run_id}; no duplicate installer build. "
                  "No application/UI code changed, so post-release desktop checks are unnecessary.")


def publish(github, version, commit, assets, signing_record=None, publisher=None,
            apple_records=None, apple_team_id=None, apple_identity=None, kind="core"):
    experimental = release_plan(kind, version).prerelease
    if signing_record is not None or publisher is not None:
        verify_signing_record(signing_record, version, commit, assets, publisher)
    if apple_records is not None:
        verify_apple_records(apple_records, version, commit, assets, apple_team_id, apple_identity)
    previous = require_unused_version(github, version, experimental)
    tag = "v" + version
    reference = github.request("POST", f"{API}/git/refs",
                               {"ref": "refs/tags/" + tag, "sha": commit})
    verify_tag(reference, version, commit)
    request = {"tag_name": tag, "target_commitish": commit}
    if previous is not None:
        request["previous_tag_name"] = previous
    notes = github.request("POST", f"{API}/releases/generate-notes", request)
    if not isinstance(notes, dict) or not isinstance(notes.get("body"), str):
        raise ReleaseError("GitHub did not return generated release notes")
    windows_notice = ("The Windows MSI is Authenticode-signed and timestamped by "
                      f"{signing_record['publisher']} through Azure Artifact Signing. "
                      if signing_record is not None else "")
    signing_notice = ("Installers are unsigned; macOS packages are not notarized. "
                      if signing_record is None else
                      windows_notice + "Linux/macOS installers remain unsigned; macOS packages are not notarized. ")
    if apple_records is not None:
        signing_notice = windows_notice or "Windows installer remains unsigned. "
        signing_notice += ("Both macOS packages are Developer ID-signed, notarized by Apple and stapled. "
                           "Linux installers remain unsigned. ")
    body = (f"Native installers built and tested from [{commit}](https://github.com/{REPOSITORY}/commit/{commit}).\n\n"
            "Installed launchers support user-authorized self-update on Windows, macOS, and supported "
            "Linux desktops. Linux requires PolicyKit and apt-get or dnf. "
            "Other Linux distributions can use the Java-bundled portable tar.gz, which checks for new "
            "versions but is updated manually. "
            "The Flatpak bundle runs on any Linux x64 desktop with Flatpak and is updated by installing a newer bundle. "
            f"{signing_notice}"
            "SHA-256 files provide integrity checks, not independent publisher signing.\n")
    if experimental:
        body = ("**Experimental launcher build** for testing upcoming changes. Only launchers that opted in to "
                "experimental launcher updates are offered it; everyone else stays on the Core channel.\n\n" + body)
    release = github.request("POST", f"{API}/releases", {
        "tag_name": tag, "target_commitish": commit,
        "name": f"MegaMek Launcher {version}{' Experimental' if experimental else ''}",
        "body": body + "\n" + notes["body"], "generate_release_notes": False,
        "draft": True, "prerelease": experimental,
    })
    identifier = verify_release(release, [], version, True, prerelease=experimental)
    identities = {}
    for asset in assets:
        metadata = github.request("POST", f"https://uploads.github.com/{API}/releases/{identifier}"
                                  f"/assets?name={quote(asset.path.name, safe='')}", file=asset.path)
        identities[asset.path.name] = verify_asset(metadata, asset, version, release.get("html_url"))
    staged = github.request("GET", f"{API}/releases/{identifier}")
    if verify_release(staged, assets, version, True, identities, experimental) != identifier:
        raise ReleaseError("Staged release ID changed")
    verify_tag(github.request("GET", f"{API}/git/ref/tags/{tag}"), version, commit)
    published = github.request("PATCH", f"{API}/releases/{identifier}",
                               {"draft": False, "prerelease": experimental,
                                "make_latest": "false" if experimental else "true"})
    if verify_release(published, assets, version, False, identities, experimental) != identifier:
        raise ReleaseError("Published release ID changed; inspect GitHub before further action")
    if not experimental:
        latest = github.request("GET", f"{API}/releases/latest")
        if verify_release(latest, assets, version, False, identities) != identifier:
            raise ReleaseError("Published release is not the latest stable release; inspect GitHub")
    print(f"Published https://github.com/{REPOSITORY}/releases/tag/{tag}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=("prepare", "candidate", "publish", "record", "finalize",
                                           "ci-plan", "signing-plan", "signing-rehearsal-plan"))
    parser.add_argument("--release", choices=RELEASE_KINDS)
    parser.add_argument("--version")
    parser.add_argument("--commit")
    parser.add_argument("--assets", type=Path)
    parser.add_argument("--base")
    parser.add_argument("--provenance", type=Path)
    parser.add_argument("--windows-signing", choices=("unsigned", "azure"), default="unsigned")
    parser.add_argument("--signing-verification", type=Path)
    parser.add_argument("--windows-publisher")
    parser.add_argument("--macos-signing", choices=("unsigned", "apple"), default="unsigned")
    parser.add_argument("--apple-verification", type=Path)
    parser.add_argument("--apple-team-id")
    parser.add_argument("--apple-signing-identity")
    args = parser.parse_args()
    root = Path.cwd()
    github = GitHub()
    if args.command in ("signing-plan", "signing-rehearsal-plan", "ci-plan"):
        if args.release is not None:
            raise ReleaseError(f"{args.command} does not take a release type")
    elif args.release is None:
        raise ReleaseError("Release commands require --release experimental, core or cut-core")
    if args.command in ("signing-plan", "signing-rehearsal-plan"):
        if any(value is not None for value in (args.version, args.commit, args.assets, args.base,
                                               args.provenance, args.signing_verification,
                                               args.windows_publisher)):
            raise ReleaseError("Signing preparation derives its configuration from release Actions settings")
        if os.environ.get("GITHUB_EVENT_NAME") != "workflow_dispatch":
            raise ReleaseError("Signing preparation requires a manual workflow dispatch")
        if args.command == "signing-plan":
            _, declaration = source_version(root)
            validate_source(declaration.group(1), root, os.environ)
            configuration = signing_configuration(os.environ)
        else:
            # Rehearsals never publish, so forks may use them to test their own signing account.
            if os.environ.get("GITHUB_REF") != "refs/heads/main":
                raise ReleaseError("Signing rehearsals must be dispatched from main")
            configuration = signing_configuration({**os.environ, "LAUNCHER_SIGNING_ENABLED": "true"})
        output = os.environ.get("GITHUB_OUTPUT")
        if not output:
            raise ReleaseError("GITHUB_OUTPUT is required for signing preparation")
        with Path(output).open("a", encoding="utf-8") as file:
            for field, value in vars(configuration).items():
                file.write(f"{field}={value}\n")
        print(f"::notice::Windows release signing mode: {configuration.mode}")
        return
    if args.command == "ci-plan":
        if any(value is not None for value in (args.version, args.commit, args.assets, args.base, args.provenance)):
            raise ReleaseError("CI planning derives its identity from the triggering checkout")
        output = os.environ.get("GITHUB_OUTPUT")
        if not output:
            raise ReleaseError("GITHUB_OUTPUT is required for CI planning")
        reused, reason = verified_release_push(github, root, os.environ)
        with Path(output).open("a", encoding="utf-8") as file:
            file.write(f"build_installers={'false' if reused else 'true'}\n")
            file.write(f"run_desktop_tests={'false' if reused else 'true'}\n")
        print(f"::notice::{reason}")
        summary = os.environ.get("GITHUB_STEP_SUMMARY")
        if summary:
            with Path(summary).open("a", encoding="utf-8") as file:
                file.write(f"### CI validation decision\n\n{reason}\n")
        return
    if args.command in ("prepare", "candidate"):
        if any(value is not None for value in (args.version, args.commit, args.assets, args.base, args.provenance)):
            raise ReleaseError("Candidate preparation derives its version from committed source")
        output = os.environ.get("GITHUB_OUTPUT")
        if not output:
            raise ReleaseError("GITHUB_OUTPUT is required for preparation")
        dispatched = require_sha(os.environ.get("GITHUB_SHA"))
        verify_checkout(root, dispatched)
        if args.command == "prepare":
            version, commit, _, _ = prepare_patch(github, root, os.environ, args.release)
            print(f"Validated {args.release} launcher {version} from {commit}; no remote writes performed")
        else:
            version, commit, base = prepare_candidate(github, root, os.environ, args.release)
            print(f"Prepared {args.release} launcher {version} at {commit}; "
                  f"{release_branch(args.release, os.environ)} remains at {base}")
        with Path(output).open("a", encoding="utf-8") as file:
            file.write(f"version={version}\ncommit={commit}\n")
            if args.command == "candidate":
                file.write(f"base={base}\n")
    else:
        if args.version is None or args.commit is None or args.assets is None:
            raise ReleaseError("Publication requires the exact prepared commit and artifact directory")
        release_branch(args.release, os.environ)
        commit = validate_source(args.version, root, os.environ, args.commit)
        verify_checkout(root, commit)
        assets = validate_files(args.assets, args.version)
        apple_records = None
        if args.macos_signing == "apple":
            if args.apple_verification is None or args.apple_team_id is None or args.apple_signing_identity is None:
                raise ReleaseError("Apple signing requires both platform records and the approved team/identity")
            apple_records = load_apple_records(args.apple_verification)
            verify_apple_records(apple_records, args.version, commit, assets,
                                 args.apple_team_id, args.apple_signing_identity)
        elif any(value is not None for value in
                 (args.apple_verification, args.apple_team_id, args.apple_signing_identity)):
            raise ReleaseError("Unsigned Mac publication must not claim Apple signing verification")
        signing_record = None
        if args.windows_signing == "azure":
            if args.signing_verification is None or args.windows_publisher is None:
                raise ReleaseError("Enabled signing requires the verification record and approved publisher")
            signing_record = load_signing_record(args.signing_verification)
            verify_signing_record(signing_record, args.version, commit, assets, args.windows_publisher)
        elif args.signing_verification is not None or args.windows_publisher is not None:
            raise ReleaseError("Unsigned publication must not claim signing verification")
        if args.command == "record":
            if args.base is not None or args.provenance is None:
                raise ReleaseError("Publication recording requires only the exact source, assets and output")
            record_publication(github, args.version, commit, assets, os.environ, args.provenance,
                               signing_record, args.windows_publisher,
                               apple_records, args.apple_team_id, args.apple_signing_identity, args.release)
            return
        if args.provenance is not None:
            raise ReleaseError("Only publication recording accepts a provenance output")
        if args.command == "publish":
            if args.base is not None:
                raise ReleaseError("Publication does not update branches; use finalize afterward")
            publish(github, args.version, commit, assets, signing_record, args.windows_publisher,
                    apple_records, args.apple_team_id, args.apple_signing_identity, args.release)
        else:
            finalize_release(github, args.version, commit, require_sha(args.base), assets, args.release)


if __name__ == "__main__":
    try:
        main()
    except ReleaseError as error:
        print(f"Launcher release/CI check failed: {error}. No automatic write retry or rollback.", file=sys.stderr)
        sys.exit(1)
