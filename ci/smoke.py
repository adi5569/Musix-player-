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


def find(label):
    found = []
    for n in nodes():
        if label in (n.get('text'), n.get('content-desc')):
            x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
            found.append(((x1 + x2) // 2, (y1 + y2) // 2, x1, x2))
    return sorted(found, key=lambda p: p[1])

def go(label, lowest=False, wait=2):
    """Atinge un element din ecranul de setări, derulând dacă e nevoie."""
    for direction in ('none', 'up', 'up', 'up', 'down', 'down', 'down', 'down'):
        if direction == 'up':
            adb('shell', 'input', 'swipe', '540', '1700', '540', '1100', '600'); time.sleep(2)
        if direction == 'down':
            adb('shell', 'input', 'swipe', '540', '900', '540', '1500', '600'); time.sleep(2)
        found = [p for p in find(label) if 250 < p[1] < 2250]
        if found:
            x, y = found[-1 if lowest else 0][:2]
            adb('shell', 'input', 'tap', str(x), str(y)); time.sleep(wait)
            print('@@TAP', label, flush=True)
            return
    print('@@MISSING', label, flush=True)

def settings():
    tap('Meniu'); tap('Setări')

def back():
    tap('Înapoi')

def actions(tag):
    out = adb('shell', 'dumpsys', 'media_session').decode(errors='ignore')
    print('@@ACTIONS', tag, re.findall(r"Action:mName='([^,]+),", out), flush=True)

def shade(name, tag=None):
    adb('shell', 'cmd', 'statusbar', 'expand-notifications'); time.sleep(5)
    shot(name)
    actions(name)

def collapse():
    adb('shell', 'cmd', 'statusbar', 'collapse'); time.sleep(3)

def clock(tag):
    seen = [n.get('text') for n in nodes() if re.fullmatch(r'\d+:\d\d', n.get('text') or '')]
    print('@@TEXT', tag, seen, flush=True)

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
tap('Melodii'); texts('melodii')
tap('Unda 1', wait=6); session('play'); shot('01-pastila')

# Ecranul de setări
settings(); shot('02-setari'); texts('setari-sus')
adb('shell', 'input', 'swipe', '540', '2000', '540', '500', '600'); time.sleep(3)
shot('03-setari-jos'); texts('setari-jos')

# Bara de progres ondulată: captură în redare, apoi pe pauză, atingere la mijloc
go('Ondulată'); back()
tap('Unda 1', lowest=True)
key(126); time.sleep(3); shot('04-ondulata'); session('wavy'); key(127); time.sleep(2); shot('05-ondulata-pauza')
bar = find('Poziția în melodie')
if bar:
    x, y, x1, x2 = bar[0]
    adb('shell', 'input', 'tap', str(x), str(y)); time.sleep(3); clock('dupa-atingere-la-mijloc')
    adb('shell', 'input', 'swipe', str(x), str(y), str(x1 + (x2 - x1) // 4), str(y), '800'); time.sleep(3); clock('dupa-tragere-la-sfert')
else:
    print('@@MISSING bara', flush=True)
tap('Închide')
settings(); go('Subțire'); back()
tap('Unda 1', lowest=True); shot('06-subtire')
tap('Închide')
settings(); go('Standard'); back()

# Notificare: butoanele
key(126); time.sleep(3)
shade('07-notif-coperta')
tap('Amestecare: oprită'); tap('Repetare: oprită'); shot('08-notif-butoane-apasate'); actions('dupa-apasare'); collapse()
# Stilurile de imagine
for chip, name in (('Estompată', '09-notif-estompata'), ('Gradient', '10-notif-gradient'), ('Fără imagine', '11-notif-fara')):
    settings(); go(chip); back(); shade(name); collapse()
settings(); go('Copertă'); go('Favorită și închidere'); back()
shade('12-notif-favorita')
tap('Adaugă la favorite'); shot('13-notif-favorita-apasata'); actions('dupa-favorita'); collapse()
tap('Liste'); texts('liste-dupa-favorita-din-notificare')
settings(); go('Niciunul'); back(); shade('14-notif-simpla'); collapse()
settings(); go('Amestecare și repetare'); back()

# Aspect: întunecat cu negru pur, bara clasică, fără culori din copertă
settings(); go('Întunecată'); go('Negru pur'); shot('15-setari-negru'); back()
tap('Melodii'); shot('16-pastila-negru')
tap('Unda 1', lowest=True); shot('17-redare-negru'); tap('Închide')
settings(); go('Bară'); go('Sistem'); go('Negru pur'); go('Culori din copertă'); back()
shot('18-bara-clasica')
tap('Unda 1', lowest=True); shot('19-fara-culori-coperta'); tap('Închide')

# Bibliotecă: sunetele scurte ascunse, fila de pornire, păstrarea setărilor
settings(); go('Culori din copertă'); go('Pastilă'); go('Ascunde sunetele scurte'); go('Liste', lowest=True); back()
tap('Melodii'); texts('melodii-fara-scurte')
adb('shell', 'am', 'force-stop', 'ro.adi.nota'); time.sleep(3)
adb('shell', 'am', 'start', '-n', 'ro.adi.nota/.MainActivity'); time.sleep(12)
texts('dupa-repornire'); shot('20-pornire-pe-liste')

# Butonul „Închide” din notificare
tap('Melodii'); tap('Unda 2', wait=6)
settings(); go('Favorită și închidere'); back()
shade('21-notif-inainte-de-inchidere')
tap('Închide', wait=5); shot('22-notif-dupa-inchidere'); actions('dupa-inchidere'); session('inchis'); collapse()
texts('aplicatie-dupa-inchidere')

log = adb('logcat', '-d').decode(errors='ignore').splitlines()
crash = [i for i, l in enumerate(log) if 'FATAL EXCEPTION' in l]
print('@@CRASHES', len(crash), flush=True)
for i in crash[:3]:
    print('\n'.join('@@LOG ' + l for l in log[i:i + 30]))
