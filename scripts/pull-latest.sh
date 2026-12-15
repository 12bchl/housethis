#!/usr/bin/env bash
set -euo pipefail

remote=/sdcard/Android/data/app.housethis/files/captures
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/captures"

newest=$(adb shell "ls -t $remote/*.jpg 2>/dev/null | head -n 1" | tr -d '\r')
[[ -n "$newest" ]] || { echo "no captures on device in $remote" >&2; exit 1; }
id=$(basename "$newest" .jpg)
stamp=${id#IMG_}
dest="$root/$stamp"

mkdir -p "$dest"
adb pull "$remote/$id.jpg" "$dest/" >/dev/null
adb pull "$remote/$id.json" "$dest/" >/dev/null || echo "warning: $id.json not on device yet (still analyzing?)" >&2
adb pull "$remote/tags.json" "$dest/" >/dev/null 2>&1 || true

ln -sfn "$stamp" "$root/latest"
echo "$id -> captures/$stamp (captures/latest)"
