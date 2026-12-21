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


if __name__ == "__main__":
    unittest.main()
