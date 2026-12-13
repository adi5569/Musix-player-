set -e
mkdir -p /tmp/music && cd /tmp/music
ffmpeg -loglevel error -f lavfi -i testsrc2=s=1600x1600 -frames:v 1 /tmp/detail.png
mp3() { # file title album cover
  ffmpeg -loglevel error -f lavfi -i sine=frequency=440:duration=120 -i "$4" -map 0:a -map 1:v -c:v copy \
    -id3v2_version 3 -disposition:v attached_pic -metadata title="$2" -metadata artist="Ana Test" -metadata album="$3" "$1"
}
mp3 art.mp3 "Cu coperta" "Zori" /tmp/detail.png
ffmpeg -loglevel error -f lavfi -i sine=frequency=330:duration=120 \
  -metadata title="Fara coperta" -metadata artist="Ana Test" -metadata album="Simplu" plain.m4a
cd "$GITHUB_WORKSPACE"
adb install -g app/build/outputs/apk/debug/app-debug.apk
adb shell mkdir -p /sdcard/Music
adb push /tmp/music/. /sdcard/Music/ >/dev/null
adb shell content call --uri content://media --method scan_volume --arg external_primary >/dev/null || true
sleep 10
python3 ci/smoke.py
