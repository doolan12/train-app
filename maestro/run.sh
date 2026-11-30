#!/usr/bin/env bash
# Runs inside the emulator job. Never fails the job, so results always get uploaded.
set -x
OUT="$GITHUB_WORKSPACE/ui-results"
mkdir -p "$OUT"
adb install -r "$GITHUB_WORKSPACE/app/build/outputs/apk/debug/app-debug.apk"
adb shell pm grant com.doolan.train android.permission.POST_NOTIFICATIONS || true
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb logcat -c
export PATH="$PATH:$HOME/.maestro/bin"
cd "$OUT"
maestro test "$GITHUB_WORKSPACE/maestro/main.yaml" --format junit --output "$OUT/main-report.xml" \
  --debug-output "$OUT/debug-main" || echo "main flow failed" >> "$OUT/FAILED.txt"
adb shell cmd uimode night yes
sleep 2
maestro test "$GITHUB_WORKSPACE/maestro/dark/dark.yaml" --format junit --output "$OUT/dark-report.xml" \
  --debug-output "$OUT/debug-dark" || echo "dark flow failed" >> "$OUT/FAILED.txt"
adb shell cmd uimode night no
adb shell settings put system font_scale 1.3
sleep 2
maestro test "$GITHUB_WORKSPACE/maestro/large/large.yaml" --format junit --output "$OUT/large-report.xml" \
  --debug-output "$OUT/debug-large" || echo "large flow failed" >> "$OUT/FAILED.txt"
adb shell settings put system font_scale 1.0
adb logcat -d > "$OUT/logcat.txt"
# Keep Maestro's failure screenshots and logs next to the rest.
find "$OUT" -path '*debug-*' -name '*.png' -exec sh -c 'cp "$1" "$2/fail-$(basename "$1")"' _ {} "$OUT" \;
find "$OUT" -path '*debug-*' -name 'maestro.log' -exec sh -c 'cp "$1" "$2/$(echo "$1" | sed "s|.*/\(debug-[a-z]*\)/.*|\1|")-maestro.log"' _ {} "$OUT" \;
exit 0
