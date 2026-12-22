"""Check CI input validation without a GitHub token or an Android signing key."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest


class RequestTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.output = self.root / "outputs"
        (self.root / "ci").mkdir()
        shutil.copy(Path(__file__).resolve().parents[1] / "ci/request.py", self.root / "ci")
        (self.root / "AndroidManifest.xml").write_text(
            '<manifest xmlns:android="http://schemas.android.com/apk/res/android" '
            'android:versionName="1.2.3" android:versionCode="17"/>'
        )

    def run_plan(self, mode, code, notes="Notes"):
        request = {"mode": mode, "versionCode": code, "notes": notes}
        (self.root / "ci/request.json").write_text(json.dumps(request))
        return subprocess.run(
            [sys.executable, str(self.root / "ci/request.py")],
            env={**os.environ, "GITHUB_OUTPUT": str(self.output)},
            capture_output=True, check=False,
        ).returncode

    def test_channels(self):
        for mode in ("preview", "test", "release"):
            self.assertEqual(self.run_plan(mode, 17, "Text\nmode=release"), 0)
            version = "1.2.3" if mode == "release" else "1.2.3-test.17"
            self.assertEqual(self.output.read_text(), f"mode={mode}\ncode=17\nversion={version}\n")
            self.output.unlink()

    def test_rejects_bad_or_mismatched_input(self):
        for args in (("release", 18), ("unknown", 17), ("test", True),
                     ("preview", 1), ("release", 17, "  "), ("test", "17")):
            self.assertNotEqual(self.run_plan(*args), 0)
            self.assertFalse(self.output.exists())


class ChannelCheckTest(unittest.TestCase):
    stable = "https://github.com/kiemlol/Acloud/releases/download/android-stable/latest.json"
    test_url = "https://localhost:9443/test-latest.json"
    help_text = "Cần URL HTTPS kết thúc bằng /test-latest.json."

    def check_channel(self, mode, literals, prefix=b"", jumbo=False):
        with tempfile.TemporaryDirectory() as folder:
            strings = Path(folder) / "strings"
            strings.write_bytes(prefix + "\n".join(
                f'000000: 1a00 0000 |0000: const-string{"/jumbo" if jumbo else ""} v0, "{value}" // string@0000'
                for value in literals
            ).encode("utf-8"))
            script = Path(__file__).resolve().parents[1] / "ci/check-channel.py"
            return subprocess.run([sys.executable, str(script), mode, str(strings)],
                                  capture_output=True, check=False).returncode

    def test_release_accepts_unreachable_help_text(self):
        self.assertEqual(self.check_channel("release", [self.stable, self.help_text]), 0)

    def test_test_channels_use_test_endpoint(self):
        for mode in ("test", "preview"):
            self.assertEqual(self.check_channel(mode, [self.test_url, self.help_text]), 0)

    def test_modified_utf8_output(self):
        self.assertEqual(self.check_channel("release", [self.stable], prefix=b"\xc0\x80\n"), 0)

    def test_jumbo_string_instruction(self):
        self.assertEqual(self.check_channel("release", [self.stable], jumbo=True), 0)

    def test_rejects_both_endpoints(self):
        for mode in ("release", "test", "preview"):
            self.assertNotEqual(self.check_channel(mode, [self.stable, self.test_url]), 0)

    def test_rejects_missing_or_wrong_endpoint(self):
        for mode in ("release", "test", "preview"):
            self.assertNotEqual(self.check_channel(mode, [self.help_text]), 0)
        self.assertNotEqual(self.check_channel("release", [self.test_url]), 0)
        self.assertNotEqual(self.check_channel("test", [self.stable]), 0)


if __name__ == "__main__":
    unittest.main()
