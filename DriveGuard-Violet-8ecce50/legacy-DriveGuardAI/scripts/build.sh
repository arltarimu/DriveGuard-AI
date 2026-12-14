#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
exec "${GRADLE_BIN:-./gradlew}" :core:test :app:assembleDebug :app:assembleDebugAndroidTest "$@"
