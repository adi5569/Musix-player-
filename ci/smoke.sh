set -e
mkdir -p /tmp/music /tmp/srv/ftp "/tmp/srv/smb/Rock/Album Sapte" "/tmp/srv/dav/Muzică de test"
ffmpeg -loglevel error -f lavfi -i color=c=0xb3261e:s=900x900 -vf "drawbox=x=120:y=120:w=660:h=660:color=white:t=50" -frames:v 1 /tmp/red.png
ffmpeg -loglevel error -f lavfi -i color=c=0x1b7f5a:s=900x900 -vf "drawbox=x=0:y=600:w=900:h=300:color=0x0b3d2e:t=fill" -frames:v 1 /tmp/green.png
ffmpeg -loglevel error -f lavfi -i color=c=0x2a4bbf:s=900x900 -vf "drawbox=x=300:y=300:w=300:h=300:color=0xf2e8cf:t=fill" -frames:v 1 /tmp/blue.png
tone() { echo "-f lavfi -i sine=frequency=$1:duration=180"; }
# FTP: MP3 cu etichete și copertă
for n in 1 2; do
  ffmpeg -loglevel error $(tone 440) -i /tmp/red.png -map 0:a -map 1:v -c:v copy -id3v2_version 3 -disposition:v attached_pic \
    -metadata title="Ftp $n" -metadata artist="Artist FTP" -metadata album="Album FTP" /tmp/srv/ftp/ftp$n.mp3
done
# SMB: FLAC cu copertă și un M4A cu indexul la final
ffmpeg -loglevel error $(tone 500) -i /tmp/green.png -map 0:a -map 1:v -c:v copy -disposition:v attached_pic \
  -metadata title="Smb Flac" -metadata artist="Artist SMB" -metadata album="Album SMB" "/tmp/srv/smb/Rock/Album Sapte/smb flac.flac"
ffmpeg -loglevel error $(tone 520) -metadata title="Smb Aac" -metadata artist="Artist SMB" -metadata album="Album SMB" \
  "/tmp/srv/smb/Rock/Album Sapte/smb aac.m4a"
# WebDAV: WAV mare, OGG și un MP3 cu copertă, în folder cu diacritice
ffmpeg -loglevel error $(tone 600) -ac 2 "/tmp/srv/dav/Muzică de test/Dav Wav.wav"
ffmpeg -loglevel error $(tone 620) -c:a libvorbis -metadata title="Dav Ogg" -metadata artist="Artist DAV" "/tmp/srv/dav/Muzică de test/dav ogg.ogg"
ffmpeg -loglevel error $(tone 640) -i /tmp/blue.png -map 0:a -map 1:v -c:v copy -id3v2_version 3 -disposition:v attached_pic \
  -metadata title="Dav Mp3" -metadata artist="Artist DAV" -metadata album="Album DAV" "/tmp/srv/dav/Muzică de test/Șansă.mp3"
# Local
ffmpeg -loglevel error $(tone 700) -metadata title="Local 1" -metadata artist="Artist Local" /tmp/music/local1.mp3
chmod -R a+rX /tmp/srv

python3 -m venv /tmp/venv && /tmp/venv/bin/pip install -q pyftpdlib wsgidav cheroot
(cd /tmp && /tmp/venv/bin/python -m pyftpdlib -i 0.0.0.0 -p 2121 -u adi -P secret123 -d /tmp/srv/ftp > /tmp/ftp.log 2>&1 & echo $! > /tmp/ftp.pid)
cat > /tmp/dav.yaml <<YAML
host: 0.0.0.0
port: 8080
provider_mapping:
  "/": "/tmp/srv/dav"
http_authenticator:
  accept_basic: true
  accept_digest: false
  default_to_digest: false
simple_dc:
  user_mapping:
    "*":
      adi:
        password: secret123
YAML
(cd /tmp && /tmp/venv/bin/wsgidav --config=/tmp/dav.yaml --server=cheroot > /tmp/dav.log 2>&1 &)
sudo useradd -M adi
printf 'secret123\nsecret123\n' | sudo smbpasswd -a -s adi
printf '[global]\nserver min protocol = SMB2\n[Muzica]\npath = /tmp/srv/smb\nread only = yes\nvalid users = adi\nforce user = runner\n' | sudo tee /etc/samba/smb.conf
sudo systemctl restart smbd
sleep 5
ss -ltn | grep -E ':(445|2121|8080) '

cd "$GITHUB_WORKSPACE"
adb install -g app/build/outputs/apk/debug/app-debug.apk
adb shell mkdir -p /sdcard/Music
adb push /tmp/music/. /sdcard/Music/ >/dev/null
adb shell content call --uri content://media --method scan_volume --arg external_primary >/dev/null || true
sleep 10
python3 ci/smoke.py
echo "--- jurnale server"
tail -5 /tmp/ftp.log; tail -15 /tmp/dav.log
