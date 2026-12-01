# Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
# SPDX-License-Identifier: GPL-3.0-or-later
"""Fills offline-repository/ from flathub/gradle-sources.json, as flatpak-builder does on Flathub.

CI uses this to prove that stageFlathub builds offline from exactly the listed artifacts.
"""

import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import sys
import tempfile
import urllib.request

REPOSITORY = "offline-repository"
ALLOWED_HOSTS = ("https://repo.maven.apache.org/", "https://plugins.gradle.org/")


class SourcesError(Exception):
    pass


def entries(sources_file):
    try:
        listed = json.loads(Path(sources_file).read_text(encoding="utf-8"))
    except (OSError, ValueError) as error:
        raise SourcesError(f"cannot read {sources_file}: {error}") from error
    if not isinstance(listed, list) or not listed:
        raise SourcesError(f"{sources_file} must be a non-empty JSON list")
    seen = set()
    for entry in listed:
        if not isinstance(entry, dict) or entry.get("type") != "file":
            raise SourcesError(f"unsupported source entry: {entry!r}")
        url, digest = entry.get("url"), entry.get("sha512")
        dest, name = entry.get("dest"), entry.get("dest-filename")
        if not isinstance(url, str) or not url.startswith(ALLOWED_HOSTS):
            raise SourcesError(f"unexpected source URL: {url!r}")
        if not isinstance(digest, str) or not re.fullmatch(r"[0-9a-f]{128}", digest):
            raise SourcesError(f"{url} has no SHA-512")
        if not isinstance(dest, str) or not isinstance(name, str):
            raise SourcesError(f"{url} has no destination")
        parts = PurePosixPath(dest).parts
        if (parts[:1] != (REPOSITORY,) or PurePosixPath(dest).is_absolute()
                or any(part in ("", ".", "..") for part in parts)
                or not re.fullmatch(r"[A-Za-z0-9._-]+", name)):
            raise SourcesError(f"{url} has an unsafe destination: {dest}/{name}")
        target = PurePosixPath(dest, name)
        if target in seen:
            raise SourcesError(f"{target} is listed twice")
        seen.add(target)
        yield url, digest, target


def sha512(path):
    digest = hashlib.sha512()
    with open(path, "rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def fetch(url, target):
    with urllib.request.urlopen(url, timeout=60) as response, open(target, "wb") as output:
        while block := response.read(1024 * 1024):
            output.write(block)


def download(sources_file, root, fetcher=fetch):
    root = Path(root)
    count = 0
    for url, digest, relative in entries(sources_file):
        target = root.joinpath(*relative.parts)
        count += 1
        if target.is_file() and sha512(target) == digest:
            continue
        target.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.NamedTemporaryFile(dir=target.parent, delete=False) as temporary:
            partial = Path(temporary.name)
        try:
            fetcher(url, partial)
            actual = sha512(partial)
            if actual != digest:
                raise SourcesError(f"SHA-512 mismatch for {url}: {actual}")
            partial.replace(target)
        finally:
            partial.unlink(missing_ok=True)
    return count


def main(arguments=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sources", default="flathub/gradle-sources.json")
    parser.add_argument("--root", default=".", help="folder that receives offline-repository/")
    options = parser.parse_args(arguments)
    try:
        count = download(options.sources, options.root)
    except SourcesError as error:
        print(f"error: {error}", file=sys.stderr)
        return 1
    print(f"{count} artifacts in {Path(options.root, REPOSITORY)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
