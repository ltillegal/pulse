#!/usr/bin/env bash
# Downloads the newest unsigned .ipa from GitHub Actions into build/Pulse.ipa
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build

if ! command -v gh >/dev/null 2>&1; then
  echo "gh CLI is not installed. Either install it (brew install gh) or download the 'ipa'"
  echo "artifact from the Actions page in the browser."
  exit 1
fi

RUN=$(gh run list --workflow "iOS build" --limit 1 --json databaseId,conclusion -q '.[0].databaseId')
if [ -z "$RUN" ] || [ "$RUN" = "null" ]; then
  echo "No workflow runs found."
  exit 1
fi

echo "Downloading IPA from run $RUN"
rm -rf build/ipa && mkdir -p build/ipa
gh run download "$RUN" -n ipa -D build/ipa
cp build/ipa/Pulse.ipa build/Pulse.ipa
ls -lh build/Pulse.ipa
