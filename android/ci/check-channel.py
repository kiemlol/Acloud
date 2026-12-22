"""Check updater endpoint literals without treating UI help text as an endpoint."""
import argparse
from pathlib import Path
import re

parser = argparse.ArgumentParser()
parser.add_argument("mode", choices=("preview", "test", "release"))
parser.add_argument("strings", type=Path)
args = parser.parse_args()
literals = set(re.findall(rb'const-string(?:/jumbo)?\s+[^,]+,\s+"([^"\n]*)"', args.strings.read_bytes()))
stable = b"https://github.com/kiemlol/Acloud/releases/download/android-stable/latest.json"
test = b"https://localhost:9443/test-latest.json"
expected, forbidden = (stable, test) if args.mode == "release" else (test, stable)
if expected not in literals:
    raise SystemExit(f"Missing updater endpoint for {args.mode}")
if forbidden in literals:
    raise SystemExit(f"Unexpected updater endpoint for {args.mode}")
print(f"Verified {args.mode} updater endpoint isolation")
