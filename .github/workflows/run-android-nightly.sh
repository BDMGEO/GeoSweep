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

# The connected test task removes its APKs. Install a fresh pair for host-driven tests.
adb install -r -t app/build/outputs/apk/play/debug/app-play-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/play/debug/app-play-debug-androidTest.apk
adb shell pm revoke app.geosweep.debug android.permission.ACCESS_FINE_LOCATION
adb shell pm revoke app.geosweep.debug android.permission.ACCESS_COARSE_LOCATION

run_case() {
  local phase="$1" method="$2" log="$artifact_dir/$1.txt"
  # am instrument may exit zero even when JUnit reports a failure.
  adb shell am instrument -w -e class "com.geoauto.app.$method" -e processDeathPhase "$phase" \
    -e requireDenied true app.geosweep.debug.test/androidx.test.runner.AndroidJUnitRunner | tee "$log"
  grep -Fq 'OK (1 test)' "$log"
}

run_case denied GeoSweepSmokeTest#deniedLocationPermissionKeepsMapAndHudAvailable
run_case prepare ProcessDeathRecoveryTest#prepareAcceptedNoticeForProcessRestart
adb shell am force-stop app.geosweep.debug
run_case verify ProcessDeathRecoveryTest#acceptedNoticeIsRestoredAfterProcessRestart
