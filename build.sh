#!/bin/bash
# Builds out/glass-tv.apk through Gradle (the app now depends on AndroidX Media3, so the raw aapt2/d8
# pipeline in the old version of this script can no longer link it). Same output path as before.
set -euo pipefail
cd "$(dirname "$0")"

./gradlew :app:assembleDebug --console=plain "$@"

APK="app/build/outputs/apk/debug/app-debug.apk"
[ -f "$APK" ] || { echo "Gradle did not produce $APK"; exit 1; }

mkdir -p out
cp "$APK" out/glass-tv.apk
ls -lh out/glass-tv.apk
