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

def typed(label, value):
    tap(label, wait=1)
    adb('shell', 'input', 'text', value)
    time.sleep(1)
    print('@@TYPED', label, flush=True)

def scroll_dialog(down=True):
    a, b = ('1500', '900') if down else ('900', '1500')
    adb('shell', 'input', 'swipe', '540', a, '540', b, '500'); time.sleep(2)

def button(label):
    """Atinge un buton din dialog, derulând dacă nu se vede."""
    if not find(label):
        scroll_dialog()
    tap(label)

def message(tag, wait=8):
    time.sleep(wait)
    texts(tag)

def playing(tag):
    session(tag + '-a'); time.sleep(5); session(tag + '-b')

def open_songs():
    tap('Melodii')

def play(title, tag):
    go(title, wait=8); playing(tag)

adb('logcat', '-c')
adb('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1')
for ime in adb('shell', 'ime', 'list', '-s').decode().split():
    adb('shell', 'ime', 'disable', ime)
time.sleep(30)
adb('shell', 'am', 'broadcast', '-a', 'android.intent.action.CLOSE_SYSTEM_DIALOGS')
adb('shell', 'am', 'start', '-n', 'ro.adi.nota/.MainActivity')
time.sleep(15)
for _ in range(3):
    if any(n.get('text') == 'Wait' for n in nodes()):
        tap('Wait')
texts('start')

settings(); shot('01-setari'); texts('setari')

# SMB, întâi cu parolă greșită
tap('Adaugă server'); shot('02-server-nou'); texts('dialog-smb')
typed('Nume (opțional)', 'NasSMB')
typed('Adresă sau IP', '10.0.2.2')
typed('Folder partajat', 'Muzica')
typed('Utilizator (opțional)', 'adi')
if not find('Parolă'): scroll_dialog()
typed('Parolă', 'gresit')
button('Testează'); message('smb-parola-gresita'); shot('03-parola-gresita')
for _ in range(8): adb('shell', 'input', 'keyevent', '67')
for n in nodes():
    if n.get('password') == 'true':
        x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
        adb('shell', 'input', 'tap', str(x2 - 30), str((y1 + y2) // 2)); time.sleep(1)
        adb('shell', 'input', 'keyevent', '123')
        for _ in range(12): adb('shell', 'input', 'keyevent', '67')
        adb('shell', 'input', 'text', 'secret123'); time.sleep(1)
button('Testează'); message('smb-test'); shot('04-smb-conectat')
tap('Salvează', wait=5)

# FTP
go('Adaugă server'); button('FTP')
typed('Nume (opțional)', 'NasFTP')
typed('Adresă sau IP', '10.0.2.2')
typed('Port (21)', '2121')
typed('Utilizator (opțional)', 'adi')
if not find('Parolă'): scroll_dialog()
typed('Parolă', 'secret123')
button('Testează'); message('ftp-test'); shot('05-ftp')
tap('Salvează', wait=5)

# WebDAV
go('Adaugă server'); button('WebDAV')
typed('Nume (opțional)', 'NasDAV')
typed('Adresă URL', 'http://10.0.2.2:8080')
typed('Utilizator (opțional)', 'adi')
if not find('Parolă'): scroll_dialog()
typed('Parolă', 'secret123')
button('Testează'); message('dav-test'); shot('06-webdav')
tap('Salvează', wait=25)
texts('setari-dupa-salvare'); shot('07-servere')

# Doar server
go('Server'); back(); time.sleep(5)
open_songs(); texts('melodii-server'); shot('08-melodii-server')

play('Ftp 1', 'ftp'); shot('09-redare-ftp-pastila')
tap('Ftp 1', lowest=True); shot('10-redare-ftp'); 
bar = find('Poziția în melodie')
if bar:
    x, y, x1, x2 = bar[0]
    adb('shell', 'input', 'tap', str(x1 + (x2 - x1) * 3 // 4), str(y)); time.sleep(6); playing('ftp-salt'); key(127); clock('ftp-dupa-salt'); key(126)
tap('Închide')

for title, tag in (('Smb Flac', 'smb-flac'), ('Smb Aac', 'smb-m4a'), ('Dav Wav', 'dav-wav'), ('Dav Ogg', 'dav-ogg'), ('Dav Mp3', 'dav-mp3')):
    play(title, tag)
    tap(title, lowest=True); shot('11-redare-' + tag)
    bar = find('Poziția în melodie')
    if bar:
        x, y, x1, x2 = bar[0]
        adb('shell', 'input', 'tap', str(x1 + (x2 - x1) * 3 // 4), str(y)); time.sleep(6); playing(tag + '-salt'); key(127); clock(tag + '-dupa-salt'); key(126)
    tap('Închide')

key(126); time.sleep(3); shade('12-notificare'); collapse()
tap('Albume'); shot('13-albume-server'); texts('albume-server')

# Local și Combinat
settings(); go('Local'); back(); open_songs(); texts('doar-local'); shot('14-local')
settings(); go('Combinat'); back(); time.sleep(8); open_songs(); texts('combinat'); shot('15-combinat')

# După repornire: lista salvată și parolele criptate
adb('shell', 'am', 'force-stop', 'ro.adi.nota'); time.sleep(3)
adb('shell', 'am', 'start', '-n', 'ro.adi.nota/.MainActivity'); time.sleep(20)
open_songs(); texts('dupa-repornire')
settings(); texts('stare-dupa-repornire'); shot('16-stare'); back()
xml = adb('shell', 'run-as', 'ro.adi.nota', 'cat', 'shared_prefs/servers.xml').decode()
print('@@PREFS parola-in-clar', 'secret123' in xml, 'are-continut', 'secret' in xml, flush=True)

# Server oprit în timpul folosirii
subprocess.run('kill $(cat /tmp/ftp.pid)', shell=True)
play('Ftp 2', 'ftp-oprit'); shot('17-server-oprit'); texts('server-oprit')
settings(); go('NasFTP'); texts('dialog-editare'); shot('18-editare')
button('Șterge'); time.sleep(3); texts('dupa-stergere'); back()
open_songs(); texts('melodii-dupa-stergere')

log = adb('logcat', '-d').decode(errors='ignore').splitlines()
crash = [i for i, l in enumerate(log) if 'FATAL EXCEPTION' in l]
print('@@CRASHES', len(crash), 'ANR', sum('ANR in ro.adi.nota' in l for l in log), flush=True)
for i in crash[:3]:
    print('\n'.join('@@LOG ' + l for l in log[i:i + 30]))
for l in [l for l in log if ' Musix ' in l or 'W Musix' in l][:15]:
    print('@@LOG', l)
