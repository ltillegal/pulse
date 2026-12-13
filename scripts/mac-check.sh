#!/usr/bin/env bash
# Checks the Mac environment before building. Read-only.
set -uo pipefail
cd "$(dirname "$0")/.."

section() { printf '\n\033[1m== %s ==\033[0m\n' "$1"; }

section "macOS"
sw_vers 2>/dev/null || echo "not macOS"

section "Xcode"
echo "xcode-select: $(xcode-select -p 2>/dev/null || echo 'not set')"
xcodebuild -version 2>/dev/null || echo "xcodebuild not found - install Xcode and run: sudo xcode-select -s /Applications/Xcode.app"

section "Swift"
swift --version 2>/dev/null | head -n 2 || true

section "SDKs"
xcodebuild -showsdks 2>/dev/null | grep -E 'iOS|Simulator' || echo "no iOS SDK - Xcode > Settings > Components"

section "iOS simulators"
xcrun simctl list runtimes 2>/dev/null | grep -i ios || echo "no iOS runtime - download it in Xcode > Settings > Components"

section "Destinations"
xcodebuild -project Pulse.xcodeproj -scheme Pulse -showdestinations 2>/dev/null | head -n 25 || true

section "Signing identities"
security find-identity -v -p codesigning 2>/dev/null || true

section "Project schemes"
xcodebuild -list -project Pulse.xcodeproj 2>/dev/null || true

section "Signing team"
# On Apple Development certificates the Team ID is the OU field; UID is the account id.
CERT=$(security find-certificate -a -c "Apple Development" -p 2>/dev/null | openssl x509 -noout -subject 2>/dev/null || true)
TEAM=$(printf '%s' "$CERT" | tr ',' '\n' | sed -n 's/.*OU *= *\([A-Z0-9]*\).*/\1/p' | head -n 1)
ACCOUNT=$(printf '%s' "$CERT" | tr ',' '\n' | sed -n 's/.*UID *= *\([A-Z0-9]*\).*/\1/p' | head -n 1)
echo "Team ID (OU):    ${TEAM:-not found}"
echo "Account UID:     ${ACCOUNT:-not found}"
echo "Use: ./scripts/build.sh device ${TEAM:-TEAMID}"

printf '\nNext: ./scripts/build.sh sim-run\n\n'
