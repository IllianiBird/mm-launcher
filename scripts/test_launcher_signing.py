# Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
# SPDX-License-Identifier: GPL-3.0-or-later

import copy
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import launcher_release as release
import launcher_signing as signing
from test_launcher_release import COMMIT, ENVIRONMENT, VERSION, FakeCiGitHub, FakeGitHub


PUBLISHER = "MegaMek Unit Test Publisher"
SIGNING_ENVIRONMENT = {
    **ENVIRONMENT,
    "GITHUB_EVENT_NAME": "workflow_dispatch",
    "LAUNCHER_SIGNING_ENABLED": "true",
    "AZURE_CLIENT_ID": "12345678-1234-1234-1234-123456789abc",
    "AZURE_TENANT_ID": "87654321-4321-4321-4321-cba987654321",
    "AZURE_SIGNING_ENDPOINT": "https://wus2.codesigning.azure.net",
    "AZURE_SIGNING_ACCOUNT": "megamek-signing",
    "AZURE_SIGNING_PROFILE": "megamek-launcher",
    "WINDOWS_SIGNING_PUBLISHER": PUBLISHER,
}
ROOT = Path(__file__).resolve().parent.parent


class LauncherSigningTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        (self.root / "build.gradle.kts").write_text(f'version = "{VERSION}"\n',
                                                  encoding="utf-8", newline="\n")
        self.source = self.root / "source"
        self.destination = self.root / "publication"
        self.verification = self.root / "verification.json"
        self.write_assets(VERSION)

    def write_assets(self, version):
        self.source.mkdir(exist_ok=True)
        for file in self.source.iterdir():
            file.unlink()
        for suffix in release.INSTALLERS:
            name = f"MegaMek-Launcher-{version}-{suffix}"
            file = self.source / name
            file.write_bytes(name.encode("ascii"))
            file.with_name(name + ".sha256").write_text(
                f"{release.digest(file)}  {name}\n", encoding="ascii")

    def prepare(self, mode="azure", version=VERSION):
        signing.prepare_assets(self.source, self.destination, version, mode)
        return release.validate_files(self.destination, version)

    def signed_record(self, version=VERSION, commit=COMMIT):
        files = []
        for suffix in release.WINDOWS_SIGNED_INSTALLERS:
            file = self.destination / f"MegaMek-Launcher-{version}-{suffix}"
            files.append({"name": file.name, "size": file.stat().st_size, "sha256": release.digest(file)})
        record = {
            "schema_version": 2, "provider": "azure-artifact-signing", "publisher": PUBLISHER,
            "issuer": "Microsoft ID Verified CS EOC CA 01", "version": version, "commit": commit,
            "signature_status": "Valid", "timestamped": True, "files": files,
        }
        self.verification.write_text(json.dumps(record), encoding="utf-8")
        return record

    def test_disabled_signing_needs_no_account_and_ignores_unused_configuration(self):
        for value in ("", "false"):
            with self.subTest(value=value):
                configuration = release.signing_configuration({
                    "LAUNCHER_SIGNING_ENABLED": value, "AZURE_CLIENT_ID": "not-configured"})
                self.assertEqual(release.SigningConfiguration("unsigned"), configuration)
        self.assertEqual("unsigned", release.signing_configuration({}).mode)

    def test_enabled_signing_captures_the_azure_configuration(self):
        output = self.root / "output"
        with patch.dict(os.environ, {**SIGNING_ENVIRONMENT, "GITHUB_OUTPUT": str(output)}, clear=True), \
                patch("launcher_release.Path.cwd", return_value=self.root), \
                patch("launcher_release.sys.argv", ["launcher_release.py", "signing-plan"]), \
                patch("launcher_release.GitHub") as github, patch("builtins.print"):
            release.main()
        values = dict(line.split("=", 1) for line in output.read_text().splitlines())
        self.assertEqual({"mode": "azure", "client_id": SIGNING_ENVIRONMENT["AZURE_CLIENT_ID"],
                          "tenant_id": SIGNING_ENVIRONMENT["AZURE_TENANT_ID"],
                          "endpoint": SIGNING_ENVIRONMENT["AZURE_SIGNING_ENDPOINT"],
                          "account": "megamek-signing", "profile": "megamek-launcher",
                          "publisher": PUBLISHER}, values)
        github.return_value.request.assert_not_called()

    def test_invalid_enable_flags_and_incomplete_enabled_configuration_fail_closed(self):
        for value in ("True", "FALSE", "1", " true", "tru", None):
            with self.subTest(flag=value), self.assertRaises(release.ReleaseError):
                release.signing_configuration({**SIGNING_ENVIRONMENT, "LAUNCHER_SIGNING_ENABLED": value})
        for key in SIGNING_ENVIRONMENT:
            if key.startswith(("AZURE_", "WINDOWS_")):
                environment = dict(SIGNING_ENVIRONMENT)
                del environment[key]
                with self.subTest(missing=key), self.assertRaises(release.ReleaseError):
                    release.signing_configuration(environment)
        for key, value in (
                ("AZURE_CLIENT_ID", "not-a-uuid"),
                ("AZURE_TENANT_ID", "12345678-1234-1234-1234-123456789abc\nmode=unsigned"),
                ("AZURE_SIGNING_ENDPOINT", "http://wus2.codesigning.azure.net"),
                ("AZURE_SIGNING_ENDPOINT", "https://wus2.codesigning.azure.net.example.com"),
                ("AZURE_SIGNING_ACCOUNT", "invalid account"),
                ("AZURE_SIGNING_PROFILE", ""),
                ("WINDOWS_SIGNING_PUBLISHER", " MegaMek"),
                ("WINDOWS_SIGNING_PUBLISHER", "MegaMek\nmode=unsigned"),
                ("WINDOWS_SIGNING_PUBLISHER", "x" * 201)):
            with self.subTest(key=key, value=value), self.assertRaises(release.ReleaseError):
                release.signing_configuration({**SIGNING_ENVIRONMENT, key: value})

    def test_signing_plan_rejects_forks_branches_and_nonmanual_events_without_outputs(self):
        output = self.root / "output"
        for changes in (
                {"GITHUB_REPOSITORY": "fork/mm-launcher"}, {"GITHUB_REF": "refs/heads/feature"},
                {"GITHUB_EVENT_NAME": "pull_request"}, {"GITHUB_EVENT_NAME": "push"},
                {"AZURE_SIGNING_PROFILE": ""}):
            with self.subTest(changes=changes), \
                    patch.dict(os.environ, {**SIGNING_ENVIRONMENT, "GITHUB_OUTPUT": str(output),
                                            **changes}, clear=True), \
                    patch("launcher_release.Path.cwd", return_value=self.root), \
                    patch("launcher_release.sys.argv", ["launcher_release.py", "signing-plan"]), \
                    patch("launcher_release.GitHub") as github, self.assertRaises(release.ReleaseError):
                release.main()
            self.assertFalse(output.exists())
            github.return_value.request.assert_not_called()

    def test_rehearsal_plan_always_signs_and_allows_forks_but_only_manual_main(self):
        output = self.root / "output"
        rehearsal = {**SIGNING_ENVIRONMENT, "GITHUB_REF": "refs/heads/main", "GITHUB_OUTPUT": str(output)}
        for changes in ({"GITHUB_REPOSITORY": "fork/mm-launcher"}, {"LAUNCHER_SIGNING_ENABLED": ""}):
            with self.subTest(changes=changes), \
                    patch.dict(os.environ, {**rehearsal, **changes}, clear=True), \
                    patch("launcher_release.sys.argv", ["launcher_release.py", "signing-rehearsal-plan"]), \
                    patch("launcher_release.GitHub"), patch("builtins.print"):
                release.main()
            self.assertIn("mode=azure\n", output.read_text())
            output.unlink()
        for changes in ({"GITHUB_REF": "refs/heads/feature"}, {"GITHUB_EVENT_NAME": "push"},
                        {"WINDOWS_SIGNING_PUBLISHER": ""}):
            with self.subTest(changes=changes), \
                    patch.dict(os.environ, {**rehearsal, **changes}, clear=True), \
                    patch("launcher_release.sys.argv", ["launcher_release.py", "signing-rehearsal-plan"]), \
                    patch("launcher_release.GitHub"), self.assertRaises(release.ReleaseError):
                release.main()
            self.assertFalse(output.exists())

    def test_staging_preserves_all_bytes_in_every_mode(self):
        expected = {file.name: file.read_bytes() for file in self.source.iterdir()}
        for mode in ("unsigned", "azure"):
            with self.subTest(mode=mode):
                self.prepare(mode)
                self.assertEqual(expected, {file.name: file.read_bytes() for file in self.destination.iterdir()})
                with self.assertRaises(FileExistsError):
                    self.prepare(mode)
                for file in self.destination.iterdir():
                    file.unlink()
                self.destination.rmdir()

    def test_unknown_staging_modes_cannot_silently_preserve_unsigned_assets(self):
        for mode in ("signpath", "unexpected-mode"):
            with self.subTest(mode=mode), self.assertRaises(release.ReleaseError):
                self.prepare(mode)
            self.assertFalse(self.destination.exists())

    def test_source_checksum_errors_stop_before_staging(self):
        file = self.source / f"MegaMek-Launcher-{VERSION}-windows-x64.msi"
        file.write_bytes(b"unexpected change")
        with self.assertRaisesRegex(release.ReleaseError, "Checksum mismatch"):
            self.prepare()
        self.assertFalse(self.destination.exists())

    def test_record_binds_publisher_issuer_source_and_the_windows_msi(self):
        assets = self.prepare()
        original = self.signed_record()
        self.assertEqual(original, release.verify_signing_record(original, VERSION, COMMIT, assets, PUBLISHER))
        with self.assertRaises(release.ReleaseError):
            release.verify_signing_record(original, VERSION, COMMIT, assets, "Someone Else")
        for key, value in (
                ("schema_version", 1), ("schema_version", True), ("provider", "signpath"),
                ("publisher", "Someone Else"), ("issuer", "Self-signed test CA"), ("issuer", None),
                ("version", "0.14.99"), ("commit", "b" * 40), ("signature_status", "NotTrusted"),
                ("timestamped", False), ("timestamped", "true"), ("files", []),
                ("files", original["files"] * 2), ("files", original["files"][0]), ("unexpected", True)):
            record = {**original, key: value}
            with self.subTest(field=key, value=value), self.assertRaises(release.ReleaseError):
                release.verify_signing_record(record, VERSION, COMMIT, assets, PUBLISHER)
        for key, value in (("sha256", "f" * 64), ("size", original["files"][0]["size"] + 1),
                           ("size", True), ("name", "other.msi")):
            record = copy.deepcopy(original)
            record["files"][0][key] = value
            with self.subTest(file_field=key, value=value), self.assertRaises(release.ReleaseError):
                release.verify_signing_record(record, VERSION, COMMIT, assets, PUBLISHER)

    def test_verification_json_is_bounded_unambiguous_and_versioned(self):
        for content in ('{"schema_version":1,"schema_version":2}', "{bad json",
                        " " * (release.SIGNING_RECORD_LIMIT + 1), ""):
            self.verification.write_text(content, encoding="utf-8")
            with self.subTest(content=content[:40]), self.assertRaises(release.ReleaseError):
                release.load_signing_record(self.verification)

    def test_staging_cli_binds_the_windows_record_to_the_staged_installers(self):
        self.prepare()
        self.signed_record()
        command = ["launcher_signing.py", "verify-windows", "--version", VERSION, "--commit", COMMIT,
                   "--assets", str(self.destination), "--windows-signing", "azure",
                   "--verification", str(self.verification)]
        with patch.dict(os.environ, SIGNING_ENVIRONMENT, clear=True), \
                patch("launcher_signing.Path.cwd", return_value=self.root), \
                patch("launcher_release.verify_checkout"), patch("builtins.print"):
            with patch("launcher_signing.sys.argv", command + ["--windows-publisher", PUBLISHER]):
                signing.main()
            for arguments in (command, command + ["--windows-publisher", "Someone Else"]):
                with self.subTest(arguments=arguments[-1]), \
                        patch("launcher_signing.sys.argv", arguments), self.assertRaises(release.ReleaseError):
                    signing.main()

    @patch("builtins.print")
    def test_signed_publication_rechecks_evidence_before_any_write_and_names_the_publisher(self, output):
        assets = self.prepare()
        record = self.signed_record()
        github = FakeGitHub()
        with self.assertRaises(release.ReleaseError):
            release.publish(github, VERSION, COMMIT, assets, {**record, "timestamped": False}, PUBLISHER)
        self.assertEqual([], github.calls)
        release.publish(github, VERSION, COMMIT, assets, record, PUBLISHER)
        self.assertIn(f"Authenticode-signed and timestamped by {PUBLISHER} through Azure Artifact Signing",
                      github.release["body"])
        self.assertIn("Linux/macOS installers remain unsigned", github.release["body"])
        self.assertNotIn("SignPath", github.release["body"])

    def test_enabled_publish_record_and_finalize_require_evidence_before_remote_work(self):
        self.prepare()
        for command in ("publish", "record", "finalize"):
            with self.subTest(command=command), \
                    patch.dict(os.environ, ENVIRONMENT, clear=True), \
                    patch("launcher_release.Path.cwd", return_value=self.root), \
                    patch("launcher_release.verify_checkout"), \
                    patch("launcher_release.GitHub") as github, \
                    patch("launcher_release.sys.argv", ["launcher_release.py", command, "--release", "core",
                          "--version", VERSION, "--commit", COMMIT, "--assets", str(self.destination),
                          "--windows-signing", "azure"]), self.assertRaises(release.ReleaseError):
                release.main()
            github.return_value.request.assert_not_called()

    @patch("builtins.print")
    def test_signed_finalize_cli_uses_verified_final_bytes_and_never_republishes(self, output):
        github = FakeCiGitHub((self.root / "build.gradle.kts").read_text())
        version, commit, base = release.prepare_candidate(github, self.root, ENVIRONMENT)
        self.write_assets(version)
        assets = self.prepare(version=version)
        record = self.signed_record(version, commit)
        release.publish(github, version, commit, assets, record, PUBLISHER)
        (self.root / "build.gradle.kts").write_text(f'version = "{version}"\n', newline="\n")
        github.calls.clear()
        with patch.dict(os.environ, ENVIRONMENT, clear=True), \
                patch("launcher_release.Path.cwd", return_value=self.root), \
                patch("launcher_release.verify_checkout"), \
                patch("launcher_release.GitHub", return_value=github), \
                patch("launcher_release.sys.argv", ["launcher_release.py", "finalize", "--release", "core",
                      "--version", version, "--commit", commit, "--base", base,
                      "--assets", str(self.destination), "--windows-signing", "azure",
                      "--signing-verification", str(self.verification),
                      "--windows-publisher", PUBLISHER]):
            release.main()
        self.assertEqual(commit, github.main["object"]["sha"])
        self.assertEqual([("PATCH", f"{release.API}/git/refs/heads/releases/0.14")],
                         [(method, endpoint) for method, endpoint, _ in github.calls if method != "GET"])

    @patch("builtins.print")
    def test_signed_provenance_supports_ci_reuse_and_detects_signing_record_drift(self, output):
        github = FakeCiGitHub((self.root / "build.gradle.kts").read_text())
        version, commit, _ = release.prepare_candidate(github, self.root, ENVIRONMENT)
        self.write_assets(version)
        assets = self.prepare(version=version)
        record = self.signed_record(version, commit)
        release.publish(github, version, commit, assets, record, PUBLISHER)
        provenance = self.root / release.PROVENANCE_FILE
        release.record_publication(github, version, commit, assets, ENVIRONMENT, provenance,
                                   record, PUBLISHER)
        retained = json.loads(provenance.read_text(encoding="utf-8"))
        self.assertEqual(record, retained["windows_signing"])
        (self.root / "build.gradle.kts").write_text(f'version = "{version}"\n', newline="\n")
        environment = {**ENVIRONMENT, "GITHUB_EVENT_NAME": "push", "GITHUB_SHA": commit}
        for changed in (False, True):
            current = copy.deepcopy(retained)
            if changed:
                current["windows_signing"]["files"][0]["sha256"] = "f" * 64
            github.retain_provenance(current)
            github.calls.clear()
            with self.subTest(changed=changed), patch("launcher_release.verify_checkout"):
                if changed:
                    with self.assertRaises(release.ReleaseError):
                        release.verified_release_push(github, self.root, environment)
                else:
                    self.assertTrue(release.verified_release_push(github, self.root, environment)[0])
            self.assertTrue(all(method == "GET" for method, _, _ in github.calls))

    def test_workflow_keeps_signing_release_only_and_consumers_bound_to_immutable_outputs(self):
        workflow = (ROOT / ".github" / "workflows" / "launcher-release.yml").read_text()
        prepare = workflow.split("\n  prepare:", 1)[1].split("\n  installers:", 1)[0]
        assets = workflow.split("\n  release-assets:", 1)[1].split("\n  publish:", 1)[0]
        publish = workflow.split("\n  publish:", 1)[1].split("\n  finalize:", 1)[0]
        finalize = workflow.split("\n  finalize:", 1)[1]
        self.assertLess(prepare.index("signing-plan"), prepare.index("launcher_release.py candidate"))
        self.assertIn("if: needs.prepare.outputs.signing_mode == 'azure'", assets)
        self.assertIn("launcher_signing.py verify-windows", assets)
        self.assertNotIn("continue-on-error", assets)
        self.assertNotIn("overwrite: true", assets)
        for consumer in (publish, finalize):
            self.assertIn("artifact-ids: ${{ needs.release-assets.outputs.artifact_id }}", consumer)
            self.assertIn("artifact-ids: ${{ needs.release-assets.outputs.verification_artifact_id }}", consumer)
            self.assertNotIn("pattern: MegaMek-Launcher-*-installers", consumer)
            self.assertIn('--windows-signing "$WINDOWS_SIGNING"', consumer)
            self.assertIn('--windows-publisher "$WINDOWS_PUBLISHER"', consumer)
        ordinary = (ROOT / ".github" / "workflows" / "launcher-archives.yml").read_text()
        self.assertIn("if: runner.os == 'Windows' && inputs.windows_signing", ordinary)
        self.assertNotIn("secrets.AZURE", ordinary)
        self.assertIn("-p 'test_launcher_*.py'", ordinary)


if __name__ == "__main__":
    unittest.main()
