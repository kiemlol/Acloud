"""Generate only a test manifest. No network, publishing or signing credentials."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
from urllib.parse import urlsplit

parser = argparse.ArgumentParser()
parser.add_argument("apk", type=Path)
parser.add_argument("url", help="HTTPS URL for that test APK on the manifest host")
args = parser.parse_args()
url = urlsplit(args.url)
if url.scheme != "https" or not url.hostname or url.username or url.password or url.fragment:
    parser.error("Use HTTPS without credentials or fragments")
info = subprocess.check_output(["aapt2", "dump", "badging", args.apk], text=True)
m = re.match(r"package: name='online\.j2mc\.acloud' versionCode='(\d+)' versionName='(\d+\.\d+\.\d+-test\.\d+)'", info)
if not m:
    parser.error("Expected an Acloud test APK")
signature = subprocess.check_output(["apksigner", "verify", "--print-certs", args.apk], text=True)
if re.findall(r"certificate SHA-256 digest: ([0-9a-f]+)", signature) != [
    "180e59e007d61881d6213526829d83f88ff59c751221f2aa8c872343c3755080"
]:
    parser.error("Not signed with the 0.3.0 key")
print(json.dumps({
    "channel": "test",
    "versionCode": int(m[1]),
    "versionName": m[2],
    "notes": "Bản thử riêng cho Acloud Android. Kiểm tra việc cài đè và giữ nguyên thế giới, cấu hình, plugin.",
    "apkUrl": args.url,
    "sha256": hashlib.sha256(args.apk.read_bytes()).hexdigest()
}, ensure_ascii=False, indent=2))
