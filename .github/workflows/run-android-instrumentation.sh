#!/usr/bin/env bash
set -Eeuo pipefail

artifact_dir="${1:?pass an artifact directory}"
mkdir -p "$artifact_dir"
trap 'status=$?; if [ "$status" -ne 0 ]; then adb exec-out screencap -p > "$artifact_dir/screenshot.png" || true; adb logcat -d -v threadtime > "$artifact_dir/logcat.txt" || true; adb shell dumpsys activity activities > "$artifact_dir/activities.txt" || true; fi' EXIT

adb shell cmd connectivity airplane-mode enable 2>/dev/null \
  || (adb shell settings put global airplane_mode_on 1 && adb shell am broadcast -a android.intent.action.AIRPLANE_MODE --ez state true >/dev/null)
adb shell svc wifi disable
adb shell svc data disable
for _ in $(seq 1 15); do
  if adb shell dumpsys connectivity | grep -Eq 'Active default network: none'; then
    break
  fi
  sleep 1
done
./gradlew --no-daemon --stacktrace :app:connectedPlayDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.requireOffline=true
