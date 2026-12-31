#!/usr/bin/env bash
set -Eeuo pipefail

artifact_dir="${1:?pass an artifact directory}"
mkdir -p "$artifact_dir"
trap 'status=$?; if [ "$status" -ne 0 ]; then adb exec-out screencap -p > "$artifact_dir/screenshot.png" || true; adb logcat -d -v threadtime > "$artifact_dir/logcat.txt" || true; adb shell dumpsys activity activities > "$artifact_dir/activities.txt" || true; fi' EXIT

adb shell svc wifi disable
adb shell svc data disable
./gradlew --no-daemon --stacktrace :app:connectedPlayDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.requireOffline=true
