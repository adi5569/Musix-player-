set -e
mkdir -p /tmp/music
for n in 1 2 3 4 5 6; do
  ffmpeg -loglevel error -f lavfi -i sine=frequency=$((400+n*40)):duration=180 -metadata title="Local $n" -metadata artist="Artist Local" -metadata album="Album Local" /tmp/music/local$n.mp3
done
ffmpeg -loglevel error -f lavfi -i sine=frequency=900:duration=180 -metadata title="Local 7" /tmp/music/local7.flac
cd "$GITHUB_WORKSPACE"
adb install -g app/build/outputs/apk/debug/app-debug.apk
adb shell mkdir -p /sdcard/Music
adb push /tmp/music/. /sdcard/Music/ >/dev/null
adb shell content call --uri content://media --method scan_volume --arg external_primary >/dev/null || true
sleep 10
cd ci && python3 startup.py
