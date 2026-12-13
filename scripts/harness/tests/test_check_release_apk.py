"""Synthetic negative controls only. They are not release evidence."""
import importlib.util
import io
import json
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import unittest
import zipfile


spec = importlib.util.spec_from_file_location("check_release", Path(__file__).resolve().parents[1] / "check_release_apk.py")
check = importlib.util.module_from_spec(spec)
spec.loader.exec_module(check)


class UnsignedComparison(unittest.TestCase):
    entries = [
        ("classes.dex", b"sample bytecode", zipfile.ZIP_DEFLATED),
        ("META-INF/info", b"sample metadata", zipfile.ZIP_STORED),
    ]

    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.unsigned = Path(temp.name) / "app-release-unsigned.apk"
        self.signed = Path(temp.name) / "signed.apk"
        self.write(self.unsigned, self.entries)
        # A ZIP comment models a different whole-file digest, not a real signature.
        self.write(self.signed, reversed(self.entries))

    def write(self, path, entries):
        with zipfile.ZipFile(path, "w") as archive:
            archive.comment = path.name.encode()
            for name, content, method in entries:
                archive.writestr(name, content, compress_type=method)

    def test_equal_entries_any_order_report_the_verified_source_digest(self):
        digest = check.sha(self.unsigned)
        self.assertEqual(check.check_unsigned(self.signed, self.unsigned, digest.upper()),
                         {"unsigned_sha256": digest, "matching_entries": 2})

    def test_reject_same_path_copy_and_untrusted_source(self):
        with self.assertRaisesRegex(ValueError, "different files"):
            check.check_unsigned(self.signed, self.signed, check.sha(self.signed))
        with self.assertRaisesRegex(ValueError, "SHA-256 mismatch"):
            check.check_unsigned(self.signed, self.unsigned, "0" * 64)
        self.unsigned.write_bytes(self.signed.read_bytes())
        with self.assertRaisesRegex(ValueError, "copy"):
            check.check_unsigned(self.signed, self.unsigned, check.sha(self.unsigned))

    def test_reject_changes_to_names_members_content_or_compression(self):
        dex, meta = self.entries
        digest = check.sha(self.unsigned)
        for entries in ([dex], [dex, meta, ("extra", b"", 0)], [dex, ("renamed", *meta[1:])],
                        [dex, (meta[0], b"changed", meta[2])], [(dex[0], dex[1], zipfile.ZIP_STORED), meta]):
            with self.subTest(entries=entries):
                self.write(self.signed, entries)
                with self.assertRaisesRegex(ValueError, "differ"):
                    check.check_unsigned(self.signed, self.unsigned, digest)

    def test_reject_duplicate_names_in_both_archives(self):
        for path in (self.unsigned, self.signed):
            with self.subTest(path=path.name):
                with self.assertWarns(UserWarning):
                    self.write(path, self.entries + [self.entries[0]])
                with self.assertRaisesRegex(ValueError, "Duplicate"):
                    check.check_unsigned(self.signed, self.unsigned, check.sha(self.unsigned))
                self.write(path, self.entries)

    def test_cli_rejects_an_incomplete_pair_before_tool_lookup(self):
        command = [sys.executable, "-B", check.__file__, self.signed, "--sha256", check.sha(self.signed)]
        for option in (["--unsigned", self.unsigned], ["--unsigned-sha256", check.sha(self.unsigned)]):
            result = subprocess.run(command + option, capture_output=True, text=True)
            self.assertEqual(result.returncode, 1)
            report = json.loads(result.stdout)
            self.assertEqual(report["status"], "FAIL")
            self.assertIn("must be supplied together", report["error"])


class ReleaseChecks(unittest.TestCase):
    def test_exactly_one_pinned_signer_with_android_8_coverage(self):
        signer = "Signer #1 certificate SHA-256 digest: bb0ea3162b2129b7411ed3a15956c6f2065c685574c1caa24fb260e452ef5247"
        good = "Verified using v2 scheme (APK Signature Scheme v2): true\nNumber of signers: 1\n" + signer
        check.check_signature(good, {})
        for bad in (good.replace("true", "false"), good.replace("bb0e", "cccc"),
                    good.replace("signers: 1", "signers: 2"), good + "\n" + signer.replace("#1", "#2")):
            with self.assertRaises(ValueError):
                check.check_signature(bad, {})

    def test_reject_preview_debug_backup_tests_wrong_version_and_extra_permissions(self):
        badge = """package: name='ru.liturgyguide' versionCode='21' versionName='1.4.0'
sdkVersion:'26'
targetSdkVersion:'35'
application-label:'Феория'
launchable-activity: name='ru.liturgyguide.ui.MainActivity' label='Феория'
"""
        badge += "".join(f"uses-permission: name='{name}'\n" for name in sorted(check.PERMS))
        xml = "E: uses-permission\n" * len(check.PERMS)
        xml += """E: application
  A: android:name(0x01010003)="ru.liturgyguide.LiturgyGuideApplication"
  A: android:allowBackup(0x01010280)=(type 0x12)0x0
"""
        check.check_manifest(badge, xml, "1.4.0", 21, {})
        for bad in (badge.replace("ru.liturgyguide'", "ru.liturgyguide.preview'"),
                    badge.replace("'21'", "'20'"), badge.replace("'1.4.0'", "'1.4.0-beta'"),
                    badge.replace("Феория", "Феория Проба"),
                    badge + "uses-permission: name='android.permission.CAMERA'\n"):
            with self.assertRaises(ValueError):
                check.check_manifest(bad, xml, "1.4.0", 21, {})
        for bad in (xml.replace("allowBackup", "other"), xml + "E: instrumentation",
                    xml + "A: android:testOnly(0x01010272)=(type 0x12)0xffffffff",
                    xml + "A: android:debuggable(0x0101000f)=(type 0x12)0xffffffff"):
            with self.assertRaises(ValueError):
                check.check_manifest(badge, bad, "1.4.0", 21, {})

    def test_zip_and_each_elf_load_segment_have_independent_alignment_requirements(self):
        def inspect(payload, second_alignment):
            name = "lib/arm64-v8a/example.so"
            elf = bytearray(64 + 2 * 56)
            elf[:6] = b"\x7fELF\x02\x01"
            struct.pack_into("<HH", elf, 16, 3, 183)
            struct.pack_into("<Q", elf, 32, 64)
            struct.pack_into("<HH", elf, 54, 56, 2)
            for i, align in enumerate((16384, second_alignment)):
                struct.pack_into("<II6Q", elf, 64 + i * 56, 1, 0, 0, 0, 0, 0, 0, align)
            buf = io.BytesIO()
            buf.write(bytes(payload - 30 - len(name)))
            with zipfile.ZipFile(buf, "w") as archive:
                archive.writestr(name, bytes(elf))
            with zipfile.ZipFile(buf) as archive:
                return check.native(archive, buf, name, "arm64-v8a")

        self.assertEqual(inspect(16384, 16384)["loads"], 2)
        with self.assertRaisesRegex(ValueError, "ZIP alignment"):
            inspect(16385, 16384)
        with self.assertRaisesRegex(ValueError, "LOAD alignment"):
            inspect(16384, 4096)
