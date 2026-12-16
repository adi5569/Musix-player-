import re, subprocess, time
from h import *

def launch():
    adb('shell', 'am', 'start', '-n', 'ro.adi.nota/.MainActivity')

def state(tag):
    out = adb('shell', 'dumpsys', 'media_session').decode(errors='ignore')
    st = re.findall(r'state=PlaybackState \{state=([A-Z_]*\(?\d+\)?), position=(\d+)', out)
    md = re.findall(r'metadata: size=\d+, description=([^\n]*)', out)
    print('@@STATE', tag, st[:2], md[:1], flush=True)

adb('shell', 'pm', 'grant', 'ro.adi.nota', 'android.permission.READ_MEDIA_AUDIO')
adb('shell', 'pm', 'grant', 'ro.adi.nota', 'android.permission.POST_NOTIFICATIONS')

def scenario(tag, wait_before_tap, song):
    print('@@SCENARIO', tag, flush=True)
    t0 = time.time()
    launch(); time.sleep(wait_before_tap)
    labels = [n.get('text') for n in nodes() if n.get('text')]
    print('@@TEXT', tag, labels[:25], flush=True)
    tap('Melodii', wait=1)
    tap(song, wait=0.5)
    time.sleep(3)
    state(tag + ' 3s after tap')
    shot(tag)
    # derulează și încearcă din nou dacă tot nu cântă
    adb('shell', 'input', 'swipe', '540', '1500', '540', '1100', '300'); time.sleep(1)
    tap(song, wait=0.5); time.sleep(3)
    state(tag + ' after scroll+retap')

scenario('fresh', 6, 'Local 2')
adb('shell', 'am', 'force-stop', 'ro.adi.nota'); time.sleep(2)
scenario('resume-quick', 1, 'Local 4')
adb('shell', 'am', 'force-stop', 'ro.adi.nota'); time.sleep(2)
scenario('resume-late', 8, 'Local 5')
