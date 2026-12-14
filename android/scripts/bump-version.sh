#!/usr/bin/env bash
# Bumps the Android version: ./scripts/bump-version.sh 1.9.2
# versionCode always increases by one; versionName is exactly what you pass.
set -euo pipefail
version="${1:?usage: bump-version.sh <version, e.g. 1.9.2>}"
cd "$(dirname "$0")/.."

python3 - "$version" <<'PY'
import pathlib, re, sys

version = sys.argv[1]
path = pathlib.Path("app/build.gradle.kts")
text = path.read_text(encoding="utf-8")

match = re.search(r"versionCode = (\d+)", text)
if not match:
    raise SystemExit("versionCode not found")
code = int(match.group(1)) + 1

text = re.sub(r"versionCode = \d+", f"versionCode = {code}", text)
text = re.sub(r'versionName = "[^"]*"', f'versionName = "{version}"', text)
path.write_text(text, encoding="utf-8")
print(f"versionCode={code} versionName={version}")
PY
