#!/bin/bash
# Removes Glass TV and puts back the Home app, screensaver and accessibility state from the latest backup.
set -uo pipefail
cd "$(dirname "$0")/.."
S="${1:?usage: tools/uninstall.sh <tv-ip>:5555}"
A="adb -s $S"
B=$(ls -d backups/*/ | tail -1)
home=$(tail -1 "$B/home_activity.txt" | tr -d '\r')
acc=$(tr -d '\r' < "$B/accessibility.txt")
dream=$(grep '^screensaver_components=' "$B/settings_secure.txt" | cut -d= -f2- | tr -d '\r')

$A shell cmd package set-home-activity --user 0 "$home"
[ -n "$acc" ] && [ "$acc" != "null" ] && $A shell settings put secure enabled_accessibility_services "$acc"
[ -n "$dream" ] && $A shell settings put secure screensaver_components "$dream"
$A uninstall com.mo.glasstv
echo "Restored Home: $home (backup $B)"
