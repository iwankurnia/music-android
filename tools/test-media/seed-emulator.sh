#!/usr/bin/env bash
# Copies the Music test songs onto a running emulator and has Android index them.
#
#   tools/test-media/seed-emulator.sh [-s emulator-5554]           # push test-media/out/* to /sdcard and scan
#   tools/test-media/seed-emulator.sh [-s emulator-5554] --remove  # delete exactly those files again
#
# Make the songs first: python tools/test-media/make_songs.py
# The NAS songs (test-media/out-nas) are not pushed: serve them with webdav_server.py instead.
set -euo pipefail
REPO="$(cd "$(dirname "$0")/../.." && pwd)"
source "$REPO/tools/common.sh"
OUT="$REPO/test-media/out"
ADB=("$ANDROID_HOME/platform-tools/adb")
if [[ "${1:-}" == "-s" ]]; then ADB+=(-s "$2"); shift 2; fi
[[ -d "$OUT" ]] || die "no test songs in $OUT: run python tools/test-media/make_songs.py"
"${ADB[@]}" get-state >/dev/null

cd "$OUT"
if [[ "${1:-}" == "--remove" ]]; then
    find . -type f | sed 's#^\./##' | while read -r f; do MSYS_NO_PATHCONV=1 "${ADB[@]}" shell rm -f "\"/sdcard/$f\"" </dev/null; done
else
    find . -type f | sed 's#^\./##' | while read -r f; do
        MSYS_NO_PATHCONV=1 "${ADB[@]}" shell mkdir -p "\"/sdcard/$(dirname "$f")\"" </dev/null
        MSYS_NO_PATHCONV=1 "${ADB[@]}" push -q "$f" "/sdcard/$f" </dev/null
    done
fi
MSYS_NO_PATHCONV=1 "${ADB[@]}" shell content call --uri content://media/ --method scan_volume --arg external_primary >/dev/null
echo "done: $(find . -type f | wc -l | tr -d ' ') files ${1:+removed}"
