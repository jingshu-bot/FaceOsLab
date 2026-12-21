"""Launch one isolated study and retrieve its results, including partial trials."""
import argparse
from pathlib import Path
import subprocess
import time
import re

p = argparse.ArgumentParser()
p.add_argument('phase', choices=['peerFixed', 'peerCamera', 'cameraDaily', 'cameraStress',
                                'jointSmoke', 'jointFixed', 'course', 'pull'])
p.add_argument('--adb', default='adb')
p.add_argument('--serial', required=True)
p.add_argument('--out', type=Path, default=Path('output/peer-mi14'))
args = p.parse_args()
args.out.mkdir(exist_ok=True, parents=True)
adb = [args.adb, '-s', args.serial]
remote = '/sdcard/Android/data/com.faceoslab.app/files'

def dirs():
    subprocess.run(adb + ['shell','mkdir','-p',remote],check=True)
    names = subprocess.check_output(adb + ['shell', 'ls', remote], text=True)
    return {n for n in names.splitlines() if re.fullmatch('peer-[0-9]+', n)}

def pull(names):
    for name in sorted(names):
        subprocess.run(adb + ['pull', remote+'/'+name, str(args.out)], check=True)

before = dirs()
if args.phase == 'pull':
    pull(before)
    raise SystemExit
stamp = int(time.time())
log = args.out / f'{args.phase}-{stamp}.log'
with log.open('wb') as f:
    proc = subprocess.Popen(adb + ['shell', 'am', 'instrument', '-w', '-e', 'phase', args.phase,
        'com.faceoslab.app.test/com.faceoslab.app.OneShotInstrumentation'], stdout=f, stderr=subprocess.STDOUT)
    if args.phase != 'course':
        time.sleep(2.5)
        if proc.poll() is None:
            subprocess.run(adb + ['shell','am','start','-n','com.faceoslab.app/.ui.MainActivity'], check=True)
    proc.wait()
result = log.read_text(encoding='utf-8',errors='replace')
print(result, flush=True)
if args.phase == 'course':
    if 'PASS' in result:
        subprocess.run(adb+['pull',remote+'/course-checks/recovery.csv',str(args.out/f'recovery-{stamp}.csv')],check=True)
else:
    pull(dirs()-before)
if proc.returncode or 'PASS' not in result:
    raise SystemExit('Check the log. If disconnected, reconnect and run pull.')
