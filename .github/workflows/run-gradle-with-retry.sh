#!/usr/bin/env bash
# Keep Gradle's failure status and retry only rate-limited dependency downloads.
set -euo pipefail
log=$(mktemp)
trap 'rm -f "$log"' EXIT
for delay in 30 90 0; do
  if ./gradlew --no-daemon --stacktrace "$@" 2>&1 | tee "$log"; then
    exit 0
  else
    status=$?
  fi
  if (( delay == 0 )) || ! grep -Eq 'Received status code 429|response code: 429' "$log"; then
    exit "$status"
  fi
  echo "::warning::Dependency download rate limited. Retrying in $delay seconds."
  sleep "$delay"
done
