#!/usr/bin/env bash
set -Eeuo pipefail

artifact_dir="${1:?pass an artifact directory}"
mkdir -p "$artifact_dir"
trap 'status=$?; if [ "$status" -ne 0 ]; then adb exec-out screencap -p > "$artifact_dir/screenshot.png" || true; adb logcat -d -v threadtime > "$artifact_dir/logcat.txt" || true; adb shell dumpsys activity activities > "$artifact_dir/activities.txt" || true; fi' EXIT

./gradlew --no-daemon --stacktrace :app:assemblePlayDebug :app:assemblePlayDebugAndroidTest

adb shell cmd connectivity airplane-mode enable 2>/dev/null \
  || (adb shell settings put global airplane_mode_on 1 && adb shell am broadcast -a android.intent.action.AIRPLANE_MODE --ez state true >/dev/null)
adb shell cmd wifi set-wifi-enabled disabled 2>/dev/null || adb shell svc wifi disable
adb shell svc data disable

offline=0
for _ in $(seq 1 30); do
  if adb shell dumpsys connectivity | grep -Eq 'Active default network: none'; then
    offline=1
    break
  fi
  sleep 1
done
if [ "$offline" -ne 1 ]; then
  echo "Emulator did not disconnect from network within 30s:" >&2
  adb shell dumpsys connectivity | head -n 40 >&2 || true
  adb shell cmd wifi status >&2 || true
  exit 1
fi

./gradlew --no-daemon --stacktrace :app:connectedPlayDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.requireOffline=true
