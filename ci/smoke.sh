set -e
mkdir -p /tmp/music && cd /tmp/music
ffmpeg -loglevel error -f lavfi -i color=c=0x2277cc:s=600x600 -frames:v 1 /tmp/blue.png
ffmpeg -loglevel error -f lavfi -i color=c=0xcc3355:s=600x600 -frames:v 1 /tmp/red.png
mp3() { # file title artist album track cover
  ffmpeg -loglevel error -f lavfi -i sine=frequency=440:duration=60 -i "$6" -map 0:a -map 1:v -c:v copy \
    -id3v2_version 3 -disposition:v attached_pic \
    -metadata title="$2" -metadata artist="$3" -metadata album="$4" -metadata track="$5" "$1"
}
mp3 unda1.mp3 "Unda 1" "Ana Test" "Zori" 1 /tmp/blue.png
mp3 unda2.mp3 "Unda 2" "Ana Test" "Zori" 2 /tmp/blue.png
mp3 val1.mp3 "Val 1" "Bogdan Test" "Apus" 1 /tmp/red.png
for ext in flac ogg opus wav m4a; do
  ffmpeg -loglevel error -f lavfi -i sine=frequency=330:duration=30 \
    -metadata title="Format $ext" -metadata artist="Bogdan Test" -metadata album="Formate" "format.$ext"
done
cd "$GITHUB_WORKSPACE"
adb install -g app/build/outputs/apk/debug/app-debug.apk
adb shell mkdir -p /sdcard/Music
adb push /tmp/music/. /sdcard/Music/ >/dev/null
adb shell content call --uri content://media --method scan_volume --arg external_primary >/dev/null || true
sleep 10
python3 ci/smoke.py
