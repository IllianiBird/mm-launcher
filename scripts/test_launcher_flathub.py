# Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
# SPDX-License-Identifier: GPL-3.0-or-later

import hashlib
import json
from pathlib import Path
import tempfile
import unittest

import launcher_flathub as flathub


CONTENT = b"jar bytes"
URL = "https://repo.maven.apache.org/maven2/a/b/1/b-1.jar"


def entry(**changes):
    value = {
        "type": "file",
        "url": URL,
        "sha512": hashlib.sha512(CONTENT).hexdigest(),
        "dest": "offline-repository/a/b/1",
        "dest-filename": "b-1.jar",
    }
    value.update(changes)
    return value


class FlathubSourcesTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.sources = self.root / "sources.json"
        self.fetched = []

    def write(self, *listed):
        self.sources.write_text(json.dumps(list(listed)), encoding="utf-8")

    def fetcher(self, content=CONTENT):
        def fetch(url, target):
            self.fetched.append(url)
            Path(target).write_bytes(content)
        return fetch

    def test_downloads_into_the_listed_destination_and_skips_verified_files(self):
        self.write(entry())
        self.assertEqual(1, flathub.download(self.sources, self.root, self.fetcher()))
        self.assertEqual(CONTENT, (self.root / "offline-repository/a/b/1/b-1.jar").read_bytes())
        flathub.download(self.sources, self.root, self.fetcher())
        self.assertEqual([URL], self.fetched)

    def test_rejects_a_mismatched_download_without_leaving_files(self):
        self.write(entry())
        with self.assertRaisesRegex(flathub.SourcesError, "SHA-512 mismatch"):
            flathub.download(self.sources, self.root, self.fetcher(b"tampered"))
        self.assertEqual([], list((self.root / "offline-repository/a/b/1").iterdir()))

    def test_rejects_unsafe_entries(self):
        for unsafe in (
            entry(type="archive"),
            entry(url="http://repo.maven.apache.org/maven2/a/b/1/b-1.jar"),
            entry(url="https://example.com/b-1.jar"),
            entry(sha512="00"),
            entry(dest="offline-repository/../escape"),
            entry(dest="/offline-repository/a"),
            entry(dest="elsewhere/a"),
            entry(**{"dest-filename": "../b-1.jar"}),
        ):
            with self.subTest(unsafe=unsafe):
                self.write(unsafe)
                with self.assertRaises(flathub.SourcesError):
                    flathub.download(self.sources, self.root, self.fetcher())
        self.assertEqual([], self.fetched)

    def test_rejects_duplicate_destinations(self):
        self.write(entry(), entry())
        with self.assertRaisesRegex(flathub.SourcesError, "listed twice"):
            flathub.download(self.sources, self.root, self.fetcher())

    def test_the_committed_sources_are_valid(self):
        committed = Path(__file__).resolve().parent.parent / "flathub" / "gradle-sources.json"
        self.assertTrue(list(flathub.entries(committed)))


if __name__ == "__main__":
    unittest.main()
