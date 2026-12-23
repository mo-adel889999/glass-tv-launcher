#!/bin/bash
# Installs Glass TV on the MiBox and makes it the Home app.
# Usage: tools/install.sh <tv-ip>:5555 [--home-key]
#   --home-key  also enables the accessibility service that forces the Home button to Glass TV
#               (only needed if Xiaomi's launcher keeps taking Home back).
# Undo: tools/uninstall.sh   (restores the launcher recorded in the latest backup)
set -euo pipefail
cd "$(dirname "$0")/.."
S="${1:?usage: tools/install.sh <tv-ip>:5555}"
A="adb -s $S"
PKG=com.mo.glasstv

ls backups/*/home_activity.txt >/dev/null 2>&1 || { echo "No backup found. Run tools/backup.sh first."; exit 1; }

echo "1/5 Installing APK"
$A install -r out/glass-tv.apk

echo "2/5 Installing GLASS Media Player (the ▶ orb opens it)"
if [ -f ../glass-media/out/glass-media.apk ]; then $A install -r ../glass-media/out/glass-media.apk
else echo "  skipped: build it first with 'cd ../glass-media && ./build.sh'"; fi

echo "3/5 Setting Home activity"
$A shell cmd package set-home-activity --user 0 "$PKG/.MainActivity" || echo "  set-home-activity failed; use the accessibility option (--home-key)"
echo "  Home now: $($A shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1)"

echo "4/5 Screensaver + microphone"
$A shell settings put secure screensaver_components "$PKG/$PKG.AmbientDream"
$A shell settings put secure screensaver_enabled 1
$A shell pm grant $PKG android.permission.RECORD_AUDIO || true

if [ "${2:-}" = "--home-key" ]; then
  echo "5/5 Home-key accessibility service"
  cur=$($A shell settings get secure enabled_accessibility_services | tr -d '\r')
  svc="$PKG/$PKG.HomeKeyService"
  case "$cur" in *"$svc"*) ;; null|"") $A shell settings put secure enabled_accessibility_services "$svc" ;;
    *) $A shell settings put secure enabled_accessibility_services "$cur:$svc" ;; esac
  $A shell settings put secure accessibility_enabled 1
else
  echo "5/5 Skipped Home-key service (pass --home-key to enable)"
fi

$A shell am start -n "$PKG/.MainActivity" >/dev/null
echo "Done. Phone page: http://$(echo "$S" | cut -d: -f1):8765  (code shown on TV via the phone icon)"
