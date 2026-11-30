# Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
# SPDX-License-Identifier: GPL-3.0-or-later
"""Stage same-run release assets and bind them to their signing verification records."""

import argparse
import os
from pathlib import Path
import shutil
import sys

import launcher_release as release


def prepare_assets(source, destination, version, mode):
    if mode not in ("unsigned", "azure"):
        raise release.ReleaseError("Windows signing mode must be unsigned or azure")
    assets = release.validate_files(source, version)
    destination.mkdir()
    for asset in assets:
        shutil.copyfile(asset.path, destination / asset.path.name)
    release.validate_files(destination, version)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=("prepare", "verify-windows", "verify-apple"))
    parser.add_argument("--version", required=True)
    parser.add_argument("--commit", required=True)
    parser.add_argument("--assets", type=Path, required=True)
    parser.add_argument("--source", type=Path)
    parser.add_argument("--verification", type=Path)
    parser.add_argument("--windows-publisher")
    parser.add_argument("--windows-signing", choices=("unsigned", "azure"), required=True)
    parser.add_argument("--apple-verification", type=Path)
    parser.add_argument("--apple-team-id")
    parser.add_argument("--apple-signing-identity")
    args = parser.parse_args()
    commit = release.validate_source(args.version, Path.cwd(), os.environ, args.commit)
    if os.environ.get("GITHUB_EVENT_NAME") != "workflow_dispatch":
        raise release.ReleaseError("Release asset preparation requires official manual dispatch")
    release.verify_checkout(Path.cwd(), commit)
    if args.command == "prepare":
        if args.source is None:
            raise release.ReleaseError("Asset preparation requires the source directory")
        prepare_assets(args.source, args.assets, args.version, args.windows_signing)
    elif args.command == "verify-windows":
        if args.windows_signing != "azure" or args.verification is None or args.windows_publisher is None:
            raise release.ReleaseError("Windows verification requires its record and the approved publisher")
        release.verify_signing_record(release.load_signing_record(args.verification), args.version, commit,
                                      release.validate_files(args.assets, args.version), args.windows_publisher)
    else:
        if any(value is None for value in
               (args.apple_verification, args.apple_team_id, args.apple_signing_identity)):
            raise release.ReleaseError("Apple staging verification requires both records and approved team/identity")
        release.verify_apple_records(release.load_apple_records(args.apple_verification),
                                     args.version, commit, release.validate_files(args.assets, args.version),
                                     args.apple_team_id, args.apple_signing_identity)
    print(f"Validated final {args.windows_signing} release assets for {args.version} at {commit}")


if __name__ == "__main__":
    try:
        main()
    except (release.ReleaseError, OSError) as error:
        print(f"Launcher signing failed: {error}. Publication must not continue.", file=sys.stderr)
        sys.exit(1)
