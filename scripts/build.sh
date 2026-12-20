#!/usr/bin/env bash
# Build script for OndaPlayer (Pulse).
#   ./scripts/build.sh sim            - build for the simulator
#   ./scripts/build.sh sim-run        - build, install and launch in the simulator
#   ./scripts/build.sh device TEAMID  - build for a device (Team ID required)
#   ./scripts/build.sh install TEAMID - build, install on the connected iPhone and launch it
#   ./scripts/build.sh ipa            - build an unsigned .ipa (for AltStore / SideStore)
#   ./scripts/build.sh open           - open the project in Xcode
set -euo pipefail
cd "$(dirname "$0")/.."

MODE="${1:-sim}"
TEAM="${2:-${DEVELOPMENT_TEAM:-}}"
PROJECT="Pulse.xcodeproj"
SCHEME="Pulse"
BUNDLE_ID="com.ludens.pulse"
DERIVED="build/DerivedData"
mkdir -p build
LOG="build/${MODE}.log"

run() {
  echo "+ $*"
  if ! "$@" 2>&1 | tee "$LOG" | tail -n 40; then
    echo
    echo "BUILD FAILED - full log: $LOG"
    echo "Send me: $LOG and the output of ./scripts/mac-check.sh"
    exit 1
  fi
}

first_simulator() {
  xcrun simctl list devices available \
    | sed -nE 's/^[[:space:]]+(iPhone[^(]*)\(([0-9A-Fa-f-]{36})\).*/\2/p' \
    | head -n 1
}

case "$MODE" in
  sim)
    run xcodebuild -project "$PROJECT" -scheme "$SCHEME" -configuration Debug \
      -destination 'generic/platform=iOS Simulator' \
      -derivedDataPath "$DERIVED" build
    echo "OK: $DERIVED/Build/Products/Debug-iphonesimulator/Pulse.app"
    ;;
  sim-run)
    DEVICE_ID="$(first_simulator)"
    if [ -z "$DEVICE_ID" ]; then
      echo "No iPhone simulator available. Xcode > Settings > Components > iOS Simulator."
      exit 1
    fi
    run xcodebuild -project "$PROJECT" -scheme "$SCHEME" -configuration Debug \
      -destination "platform=iOS Simulator,id=$DEVICE_ID" \
      -derivedDataPath "$DERIVED" build
    xcrun simctl boot "$DEVICE_ID" 2>/dev/null || true
    open -a Simulator
    xcrun simctl install "$DEVICE_ID" "$DERIVED/Build/Products/Debug-iphonesimulator/Pulse.app"
    xcrun simctl launch "$DEVICE_ID" "$BUNDLE_ID"
    ;;
  device)
    if [ -z "$TEAM" ]; then
      echo "Team ID required: ./scripts/build.sh device ABCDE12345"
      echo "It is the OU field of the Apple Development certificate - see ./scripts/mac-check.sh."
      exit 1
    fi
    run xcodebuild -project "$PROJECT" -scheme "$SCHEME" -configuration Debug \
      -destination 'generic/platform=iOS' \
      -derivedDataPath "$DERIVED" \
      DEVELOPMENT_TEAM="$TEAM" CODE_SIGN_STYLE=Automatic \
      -allowProvisioningUpdates -allowProvisioningDeviceRegistration build
    echo "OK. Installing on the phone is easier from Xcode (Cmd+R): signing and install are automatic."
    ;;
  ipa)
    run xcodebuild -project "$PROJECT" -scheme "$SCHEME" -configuration Release \
      -destination 'generic/platform=iOS' \
      -derivedDataPath "$DERIVED" \
      CODE_SIGNING_ALLOWED=NO build
    APP="$DERIVED/Build/Products/Release-iphoneos/Pulse.app"
    rm -rf build/Payload
    mkdir -p build/Payload
    cp -R "$APP" build/Payload/
    rm -f build/Pulse.ipa
    (cd build && zip -qry Pulse.ipa Payload)
    echo "IPA: build/Pulse.ipa — install it via AltStore"
    ;;
  install)
    if [ -z "$TEAM" ]; then
      echo "Team ID required: ./scripts/build.sh install ABCDE12345"
      exit 1
    fi
    run xcodebuild -project "$PROJECT" -scheme "$SCHEME" -configuration Debug \
      -destination 'generic/platform=iOS' \
      -derivedDataPath "$DERIVED" \
      DEVELOPMENT_TEAM="$TEAM" CODE_SIGN_STYLE=Automatic \
      -allowProvisioningUpdates -allowProvisioningDeviceRegistration build

    DEVICE_ID="$(xcrun devicectl list devices 2>/dev/null \
      | grep -oE '[0-9A-Fa-f]{8}-([0-9A-Fa-f]{4}-){3}[0-9A-Fa-f]{12}' | head -n 1)"
    if [ -z "$DEVICE_ID" ]; then
      echo "No paired iPhone found. Connect it by cable, unlock it and tap 'Trust'."
      echo "Devices devicectl can see:"
      xcrun devicectl list devices || true
      exit 1
    fi

    APP="$DERIVED/Build/Products/Debug-iphoneos/Pulse.app"
    echo "Installing on $DEVICE_ID"
    xcrun devicectl device install app --device "$DEVICE_ID" "$APP"
    xcrun devicectl device process launch --device "$DEVICE_ID" --terminate-existing "$BUNDLE_ID"
    ;;
  open)
    open "$PROJECT"
    ;;
  *)
    echo "Modes: sim | sim-run | device TEAMID | install TEAMID | ipa | open"
    exit 1
    ;;
esac
