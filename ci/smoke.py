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
adb('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1')
time.sleep(30)  # let the freshly booted emulator settle
adb('shell', 'am', 'broadcast', '-a', 'android.intent.action.CLOSE_SYSTEM_DIALOGS')
adb('shell', 'am', 'start', '-n', 'ro.adi.nota/.MainActivity')
time.sleep(15)
for _ in range(3):
    if any(n.get('text') == 'Wait' for n in nodes()):
        tap('Wait')
texts('start')

def place(label, lowest=False):
    found = []
    for n in nodes():
        if label in (n.get('text'), n.get('content-desc')):
            x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
            found.append(((x1 + x2) // 2, (y1 + y2) // 2))
    if not found:
        return None
    return sorted(found, key=lambda p: p[1])[-1 if lowest else 0]

def order(tag):
    rows = []
    for n in nodes():
        if re.fullmatch(r'(Unda|Val) \d', n.get('text') or ''):
            rows.append((int(re.findall(r'\d+', n.get('bounds'))[1]), n.get('text')))
    print('@@TEXT', tag, ' > '.join(t for _, t in sorted(rows)), flush=True)

tap('Melodii'); shot('01-melodii')
tap('Opțiuni: Unda 2'); shot('02-meniu'); tap('Adaugă la favorite')
tap('Unda 1', wait=5); session('play')
tap('Opțiuni: Val 2'); tap('Redă următoarea')
tap('Opțiuni: Val 1'); tap('Adaugă la coadă')
key(127)
tap('Unda 1', lowest=True); shot('03-redare'); texts('redare')
tap('Favorită'); shot('04-favorita')
tap('Coada de redare'); order('coada-initiala'); shot('05-coada')
tap('Scoate: Unda 2'); order('dupa-stergere')
p = place('Mută: Unda 3')
if p:
    adb('shell', 'input', 'swipe', str(p[0]), str(p[1]), str(p[0]), str(p[1] - 400), '1200'); time.sleep(3)
    print('@@TAP drag Unda 3', flush=True)
else:
    print('@@MISSING handle', flush=True)
order('dupa-tragere'); shot('06-coada-editata')
tap('Următoarea'); session('next'); key(127); texts('dupa-next')
tap('Scoate: Val 2', wait=4); session('removed-current'); key(127); texts('dupa-stergerea-curentei')
tap('Coada de redare')
tap('Opțiuni de redare'); shot('07-temporizator'); tap('Oprire în 15 min'); shot('08-temporizator-activ'); texts('temporizator')
tap('Închide'); shot('08b-mini-player')
tap('Liste'); tap('Listă nouă'); adb('shell', 'input', 'text', 'Drum'); time.sleep(2); tap('Creează')
tap('Melodii'); tap('Opțiuni: Val 1'); tap('Adaugă în listă'); shot('09-adauga-in-lista'); tap('Drum')
tap('Liste'); shot('10-liste'); texts('liste')
tap('Drum'); shot('11-lista-drum'); texts('lista-drum'); key(4)
tap('Favorite'); order('favorite'); key(4)
tap('Melodii'); order('sortare-titlu'); tap('Sortează'); shot('11b-sortare'); tap('Artist'); order('sortare-artist')
# Listele rămân după repornirea aplicației.
adb('shell', 'am', 'force-stop', 'ro.adi.nota'); time.sleep(2)
adb('shell', 'cmd', 'uimode', 'night', 'yes')
adb('shell', 'am', 'start', '-n', 'ro.adi.nota/.MainActivity'); time.sleep(10)
tap('Liste'); texts('dupa-repornire')
tap('Melodii'); tap('Val 1', wait=5); key(127); tap('Val 1', lowest=True); shot('12-redare-intunecat')

log = adb('logcat', '-d').decode(errors='ignore').splitlines()
crash = [i for i, l in enumerate(log) if 'FATAL EXCEPTION' in l]
print('@@CRASHES', len(crash), flush=True)
for i in crash[:3]:
    print('\n'.join('@@LOG ' + l for l in log[i:i + 30]))
