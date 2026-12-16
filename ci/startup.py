import re, subprocess, time
from h import *

def launch():
    adb('shell', 'am', 'start', '-n', 'ro.adi.nota/.MainActivity')

def state(tag):
    out = adb('shell', 'dumpsys', 'media_session').decode(errors='ignore')
    st = re.findall(r'state=PlaybackState \{state=([A-Z_]*\(?\d+\)?), position=(\d+)', out)
    md = re.findall(r'metadata: size=\d+, description=([^\n]*)', out)
    print('@@STATE', tag, st[:1], md[:1], flush=True)

def set_start_tab(tab):
    xml = f'<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map><string name="startTab">{tab}</string></map>'
    subprocess.run(['adb', 'shell', 'run-as', 'ro.adi.nota', 'sh', '-c',
                    f"mkdir -p shared_prefs && echo '{xml}' > shared_prefs/settings.xml"])

adb('shell', 'pm', 'grant', 'ro.adi.nota', 'android.permission.READ_MEDIA_AUDIO')
adb('shell', 'pm', 'grant', 'ro.adi.nota', 'android.permission.POST_NOTIFICATIONS')

# pregătire: pornește o piesă ca să existe o coadă salvată
launch(); time.sleep(6)
tap('Melodii', wait=1); tap('Local 1', wait=3); state('prep')
adb('shell', 'am', 'force-stop', 'ro.adi.nota'); time.sleep(2)

set_start_tab('SONGS')
for n, song in enumerate(['Local 3', 'Local 5', 'Local 6']):
    print('@@RUN', n, song, flush=True)
    launch(); time.sleep(5)
    print('@@TEXT', [x.get('text') for x in nodes() if x.get('text')][:14], flush=True)
    tap(song, wait=0.5)          # direct, fără să schimb fila și fără derulare
    time.sleep(3); state(f'run{n} direct tap')
    shot(f'run{n}')
    adb('shell', 'input', 'swipe', '540', '1500', '540', '1000', '300'); time.sleep(1)
    adb('shell', 'input', 'swipe', '540', '1000', '540', '1500', '300'); time.sleep(1)
    tap(song, wait=0.5); time.sleep(3); state(f'run{n} after scroll')
    adb('shell', 'am', 'force-stop', 'ro.adi.nota'); time.sleep(2)
