#!/usr/bin/env bash
# Switches the connected phone to ADB over Wi-Fi (Android 8-10 needs USB once).
set -euo pipefail
ADB="${ADB:-adb}"

if ! $ADB devices | grep -q "device$"; then
  echo "No USB device. Connect the cable once, then rerun."
  exit 1
fi

IP=$($ADB shell ip -f inet addr show wlan0 | sed -n 's/.*inet \([0-9.]*\)\/.*/\1/p' | head -1)
if [ -z "$IP" ]; then
  echo "Could not read the phone's Wi-Fi address."
  exit 1
fi

$ADB tcpip 5555 >/dev/null 2>&1 || true
sleep 2
$ADB connect "$IP:5555"
echo "Now usable as: adb -s $IP:5555 ..."
