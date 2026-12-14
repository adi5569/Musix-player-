set -e
mkdir -p /tmp/music && cd /tmp/music
ffmpeg -loglevel error -f lavfi -i color=c=0xb3261e:s=900x900 -vf "drawbox=x=120:y=120:w=660:h=660:color=white:t=50,drawbox=x=330:y=330:w=240:h=240:color=0xffc857:t=fill" -frames:v 1 /tmp/red.png
ffmpeg -loglevel error -f lavfi -i color=c=0x1b7f5a:s=900x900 -vf "drawbox=x=0:y=600:w=900:h=300:color=0x0b3d2e:t=fill,drawbox=x=300:y=150:w=300:h=300:color=0xf2e8cf:t=fill" -frames:v 1 /tmp/green.png
mp3() { # file title artist album track cover
  ffmpeg -loglevel error -f lavfi -i sine=frequency=440:duration=180 -i "$6" -map 0:a -map 1:v -c:v copy \
    -id3v2_version 3 -disposition:v attached_pic \
    -metadata title="$2" -metadata artist="$3" -metadata album="$4" -metadata track="$5" "$1"
}
for n in 1 2 3; do mp3 unda$n.mp3 "Unda $n" "Zoe Test" "Zori" $n /tmp/red.png; done
for n in 1 2; do mp3 val$n.mp3 "Val $n" "Ana Test" "Apus" $n /tmp/green.png; done
ffmpeg -loglevel error -f lavfi -i sine=frequency=600:duration=10 -metadata title="Scurt" scurt.mp3
cd "$GITHUB_WORKSPACE"
adb install -g app/build/outputs/apk/debug/app-debug.apk
adb shell mkdir -p /sdcard/Music
adb push /tmp/music/. /sdcard/Music/ >/dev/null
adb shell content call --uri content://media --method scan_volume --arg external_primary >/dev/null || true
sleep 10
python3 ci/smoke.py
