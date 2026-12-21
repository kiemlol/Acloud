"""Validate a release request without exposing notes as shell/GitHub expressions."""
import json
import os
from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
request = json.loads((root / "ci/request.json").read_text())
mode, code = request["mode"], request["versionCode"]
if mode not in ("preview", "test", "release") or type(code) is not int or not 10 <= code < 1000000000:
    raise SystemExit("Expected preview/test/release and a new integer versionCode")
notes = request["notes"]
if not isinstance(notes, str) or not notes.strip() or len(notes) > 1800 or "\0" in notes:
    raise SystemExit("Missing or invalid notes")
manifest = ET.parse(root / "AndroidManifest.xml").getroot()
ns = "{http://schemas.android.com/apk/res/android}"
version = manifest.get(ns + "versionName")
if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version):
    raise SystemExit("Invalid versionName")
if mode == "release":
    if str(code) != manifest.get(ns + "versionCode"):
        raise SystemExit("Update AndroidManifest.xml for the release")
else:
    version += f"-test.{code}"
with open(os.environ["GITHUB_OUTPUT"], "a") as out:
    print(f"mode={mode}\ncode={code}\nversion={version}", file=out)
