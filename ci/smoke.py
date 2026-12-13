import base64, re, subprocess, time
import xml.etree.ElementTree as ET

def adb(*args):
    return subprocess.run(['adb', *args], capture_output=True).stdout

def key(code):
    adb('shell', 'input', 'keyevent', str(code))
    time.sleep(1)

def nodes():
    for attempt in range(4):
        adb('shell', 'rm', '-f', '/sdcard/ui.xml')
        adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml')
        xml = adb('exec-out', 'cat', '/sdcard/ui.xml')
        if xml.startswith(b'<?xml'):
            return list(ET.fromstring(xml).iter('node'))
        key(127)  # pause: the moving progress bar keeps the UI from going idle
    return []

def tap(label, lowest=False, wait=3):
    found = []
    for n in nodes():
        if label in (n.get('text'), n.get('content-desc')):
            x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
            found.append(((x1 + x2) // 2, (y1 + y2) // 2))
    if not found:
        print('@@MISSING', label, flush=True)
        return
    x, y = max(found, key=lambda p: p[1]) if lowest else min(found, key=lambda p: p[1])
    adb('shell', 'input', 'tap', str(x), str(y))
    print('@@TAP', label, flush=True)
    time.sleep(wait)

def texts(tag):
    seen = [n.get('text') or n.get('content-desc') for n in nodes()]
    print('@@TEXT', tag, ' | '.join(t for t in seen if t), flush=True)

def shot(name):
    open(name + '.png', 'wb').write(adb('exec-out', 'screencap', '-p'))
    subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-i', name + '.png',
                    '-vf', 'scale=360:-1', '-q:v', '6', name + '.jpg'], check=True)
    data = base64.b64encode(open(name + '.jpg', 'rb').read()).decode()
    for i in range(0, len(data), 3000):
        print(f'@@SHOT {name} {data[i:i + 3000]}', flush=True)

def session(tag):
    out = adb('shell', 'dumpsys', 'media_session').decode(errors='ignore')
    states = re.findall(r'state=PlaybackState \{state=([A-Z_]*\(?\d+\)?), position=(\d+)', out)
    print('@@SESSION', tag, states, flush=True)

adb('logcat', '-c')
adb('shell', 'am', 'start', '-n', 'ro.adi.nota/.MainActivity')
time.sleep(12)
shot('01-albume'); texts('albume')
tap('Artiști'); shot('02-artisti'); texts('artisti')
tap('Melodii'); shot('03-melodii'); texts('melodii')
tap('Unda 1', wait=5); session('after-tap')
shot('04-miniplayer')
key(127); session('paused')
tap('Unda 1', lowest=True); shot('05-nowplaying'); texts('nowplaying')
tap('Coada de redare'); shot('06-coada'); texts('coada')
tap('Unda 2', wait=4); session('queue-jump')
key(4); key(4)
tap('Albume'); tap('Zori'); shot('07-album'); texts('album')
key(4)
tap('Caută'); adb('shell', 'input', 'text', 'Val'); time.sleep(3); shot('08-cautare'); texts('cautare')
key(4); key(4)
# Background playback and every format in turn.
tap('Melodii')
for ext in ['flac', 'ogg', 'opus', 'wav', 'm4a']:
    key(127)
    tap(f'Format {ext}', wait=4)
    session(ext)
key(3); time.sleep(4); session('home')
adb('shell', 'cmd', 'statusbar', 'expand-notifications'); time.sleep(3); shot('09-notificare')
adb('shell', 'cmd', 'statusbar', 'collapse')
adb('shell', 'cmd', 'uimode', 'night', 'yes')
adb('shell', 'am', 'start', '-n', 'ro.adi.nota/.MainActivity'); time.sleep(6)
shot('10-intunecat')

log = adb('logcat', '-d').decode(errors='ignore').splitlines()
crash = [i for i, l in enumerate(log) if 'FATAL EXCEPTION' in l]
print('@@CRASHES', len(crash), flush=True)
for i in crash[:3]:
    print('\n'.join('@@LOG ' + l for l in log[i:i + 30]))
