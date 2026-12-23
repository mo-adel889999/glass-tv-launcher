#!/bin/bash
# Full backup of the MiBox: APKs of user apps, launcher, settings, package state.
# Usage: tools/backup.sh <tv-ip>:5555
set -u
S="${1:?usage: tools/backup.sh <tv-ip>:5555}"
A="adb -s $S"
OUT="$(cd "$(dirname "$0")/.." && pwd)/backups/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$OUT/apks"
echo "Backup -> $OUT"

$A shell getprop > "$OUT/getprop.txt"
for ns in system secure global; do $A shell settings list $ns > "$OUT/settings_$ns.txt"; done
$A shell pm list packages -f > "$OUT/packages_all.txt"
$A shell pm list packages -3 > "$OUT/packages_user.txt"
$A shell pm list packages -d > "$OUT/packages_disabled.txt"
$A shell pm list packages -e > "$OUT/packages_enabled.txt"
$A shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME > "$OUT/home_activity.txt"
$A shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME > "$OUT/home_candidates.txt"
$A shell dumpsys package preferred-activities > "$OUT/preferred_activities.txt"
$A shell settings get secure enabled_accessibility_services > "$OUT/accessibility.txt"

# APKs: every user app + every HOME-capable app (current launcher), including split APKs.
{ sed 's/^package://' "$OUT/packages_user.txt"
  grep -oE '^[a-zA-Z0-9_.]+/' "$OUT/home_candidates.txt" | tr -d / ; } | sort -u > "$OUT/apk_list.txt"
while read -r pkg; do
  [ -z "$pkg" ] && continue
  mkdir -p "$OUT/apks/$pkg"
  for p in $($A shell pm path "$pkg" </dev/null | sed 's/^package://' | tr -d '\r'); do
    $A pull "$p" "$OUT/apks/$pkg/" </dev/null >/dev/null 2>&1 || echo "  ! failed $pkg $p"
  done
  echo "  ok $pkg"
done < "$OUT/apk_list.txt"

# Restore script
cat > "$OUT/restore.sh" <<'EOF'
#!/bin/bash
# Reinstalls backed-up user apps, re-enables packages that were enabled, restores HOME.
S="${1:?usage: restore.sh <tv-ip>:5555}"; A="adb -s $S"; D="$(cd "$(dirname "$0")" && pwd)"
for dir in "$D"/apks/*/; do
  n=$(ls "$dir"*.apk 2>/dev/null | wc -l)
  [ "$n" -eq 0 ] && continue
  if [ "$n" -eq 1 ]; then $A install -r -d "$dir"*.apk; else $A install-multiple -r -d "$dir"*.apk; fi
done
sed 's/^package://' "$D/packages_enabled.txt" | tr -d '\r' | while read -r p; do $A shell pm enable "$p" </dev/null >/dev/null 2>&1; done
home=$(tail -1 "$D/home_activity.txt" | tr -d '\r')
[ -n "$home" ] && $A shell cmd package set-home-activity --user 0 "$home"
echo "Restore done. Home: $home"
EOF
chmod +x "$OUT/restore.sh"
du -sh "$OUT"; echo "Current HOME: $(tail -1 "$OUT/home_activity.txt")"
