#!/usr/bin/env bash
set -euo pipefail
fixture=$(realpath "${1:?Usage: scripts/android-smoke.sh PEDESTRIAN_MP4}")
if [[ -n "${DRIVEGUARD_ROAD_FIXTURE:-}" ]]; then
    DRIVEGUARD_ROAD_FIXTURE=$(realpath "$DRIVEGUARD_ROAD_FIXTURE")
fi
if [[ -n "${DRIVEGUARD_HUD_FIXTURE:-}" ]]; then
    DRIVEGUARD_HUD_FIXTURE=$(realpath "$DRIVEGUARD_HUD_FIXTURE")
fi
if [[ -n "${DRIVEGUARD_HUD_SCREENSHOT:-}" && -z "${DRIVEGUARD_HUD_FIXTURE:-}" ]]; then
    printf '%s\n' 'A HUD screenshot requires DRIVEGUARD_HUD_FIXTURE.' >&2
    exit 1
fi
if [[ -n "${DRIVEGUARD_HUD_SCREENSHOT:-}" ]]; then
    DRIVEGUARD_HUD_SCREENSHOT=$(realpath -m "$DRIVEGUARD_HUD_SCREENSHOT")
    if [[ -e "$DRIVEGUARD_HUD_SCREENSHOT" ]]; then
        printf '%s\n' 'The HUD screenshot path already exists.' >&2
        exit 1
    fi
fi
cd "$(dirname "$0")/.."
if [[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" != 1 ]]; then
    printf '%s\n' 'Wait for Android to finish booting before installing the test APKs.' >&2
    exit 1
fi
"${GRADLE_BIN:-./gradlew}" :app:assembleDebug :app:assembleDebugAndroidTest "${@:2}"
adb install --no-streaming -r app/build/outputs/apk/debug/app-debug.apk
adb install --no-streaming -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell 'run-as ai.driveguard mkdir -p files'
adb shell -T 'run-as ai.driveguard sh -c "cat > files/pedestrian-test.mp4"' < "$fixture"
classes=ai.driveguard.ReplayInferenceTest
expected=2
if [[ -n "${DRIVEGUARD_ROAD_FIXTURE:-}" ]]; then
    adb shell -T 'run-as ai.driveguard sh -c "cat > files/road-test.mp4"' < "$DRIVEGUARD_ROAD_FIXTURE"
    classes+=,ai.driveguard.LaneReplayTest
    expected=$((expected + 1))
fi

if [[ "${DRIVEGUARD_FILE_SMOKE:-0}" == 1 ]]; then
    classes+=,ai.driveguard.RecordingBackupTest,ai.driveguard.RecordingReplayTest,ai.driveguard.RecordingRecoveryTest
    expected=$((expected + 3))
    if [[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -ge 29 ]]; then
        classes+=,ai.driveguard.ExternalVideoTest
        expected=$((expected + 1))
    fi
fi

if [[ "${DRIVEGUARD_RECORDING_SMOKE:-0}" == 1 ]]; then
    classes+=,ai.driveguard.DashcamTest,ai.driveguard.ImpactRecordingTest
    expected=$((expected + 4))
fi
instrument_args=()
if [[ -n "${DRIVEGUARD_HUD_FIXTURE:-}" ]]; then
    if [[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -lt 29 ]]; then
        printf '%s\n' 'The MediaStore HUD test requires Android 10 or newer.' >&2
        exit 1
    fi
    adb shell -T 'run-as ai.driveguard sh -c "cat > files/public-road-curves.mp4"' < "$DRIVEGUARD_HUD_FIXTURE"
    classes+=,ai.driveguard.PublicRoadReplayTest#curvedRoad,ai.driveguard.DriveHudTest
    expected=$((expected + 2))
    if [[ -n "${DRIVEGUARD_HUD_SCREENSHOT:-}" ]]; then
        instrument_args+=(-e captureRoadUi true)
    fi
fi
summary="OK ($expected tests)"

results=$(mktemp)
trap 'rm -f "$results"' EXIT
adb shell am instrument -w -r -e class "$classes" "${instrument_args[@]}" ai.driveguard.test/androidx.test.runner.AndroidJUnitRunner |
    tee "$results"
grep -Fq "$summary" "$results"
if [[ -n "${DRIVEGUARD_HUD_SCREENSHOT:-}" ]]; then
    screenshot=$(mktemp "${DRIVEGUARD_HUD_SCREENSHOT}.XXXXXX")
    trap 'rm -f "$results" "$screenshot"' EXIT
    adb exec-out run-as ai.driveguard cat cache/road-ui-screen.png > "$screenshot"
    [[ -s "$screenshot" ]]
    mv -- "$screenshot" "$DRIVEGUARD_HUD_SCREENSHOT"
fi
