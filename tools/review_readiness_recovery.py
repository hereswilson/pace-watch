"""Guarded local Wear initial/refresh pre-run recovery review; fake repository, production UI."""
import argparse
import hashlib
import json
import os
import re
from pathlib import Path
import shutil
import subprocess
import sys

root = Path(__file__).resolve().parents[1]
adb = os.environ.get('ADB') or shutil.which('adb')
if not adb:
    raise SystemExit('Set ADB')
parser = argparse.ArgumentParser()
parser.add_argument('--initial', action='store_true')
args = parser.parse_args()
serial = 'emulator-5554'
def call(*args):
    return subprocess.check_output([adb, '-s', serial, *args], text=True, timeout=30).strip()
assert call('shell', 'getprop', 'ro.kernel.qemu') == '1'
assert 'feature:android.hardware.type.watch' in call('shell', 'pm', 'list', 'features')
assert '.platform.RunService' not in call('shell', 'dumpsys', 'activity', 'services', 'dev.wilson.pacewatch')
apk = root/'app/build/outputs/apk/debug/app-debug.apk'
assert 'Success' in call('install', '-r', '-g', str(apk))
sys.path.insert(0, str(root))
import review_ui as ui
ui.OUT = root/('build/verification/readiness-initial-recovery-ui' if args.initial else 'build/verification/readiness-recovery-ui')
ui.OUT.mkdir(parents=True, exist_ok=True)
original = {key: call('shell', 'settings', 'get', 'system', key) for key in ('font_scale', 'screen_off_timeout')}
def reveal(label):
    # Enlarged readiness text needs more than the legacy helper's eight swipes.
    for _ in range(20):
        if label in ui.texts():
            return
        ui.swipe()
    raise AssertionError((label, ui.texts()))

report = {'passed': False, 'apkSha256': hashlib.sha256(apk.read_bytes()).hexdigest(), 'fontScales': ['1.0', '1.3', '2.0'], 'journeys': [], 'scope': ('Synthetic initial pre-run failure and retry' if args.initial else 'Synthetic pre-run refresh failure and retry') + ' through production UI; no real sensors or account', 'size': call('shell','wm','size'), 'density': call('shell','wm','density')}
try:
    call('shell', 'settings', 'put', 'system', 'screen_off_timeout', '600000')
    height = int(re.findall(r'(\d+)x(\d+)', report['size'])[-1][1])
    for scale in ('1.0', '1.3', '2.0'):
        call('shell', 'settings', 'put', 'system', 'font_scale', scale)
        ui.launch('ready-readiness-retry' if args.initial else 'readiness-retry')
        retry = 'Pre-run checks' if args.initial else 'Refresh checks'
        reveal(retry)
        ui.tap(retry)
        ui.shot('error-'+scale)
        message = 'Unable to check watch readiness. Try again.' if args.initial else 'Unable to refresh checks. Try again.'
        nodes = [n for n in ui.hierarchy().iter('node') if n.get('text') == message]
        assert nodes, ui.texts()
        bounds = list(map(int, re.findall(r'\d+', nodes[0].get('bounds'))))
        assert bounds[1] >= height*.12 and bounds[3] <= height*.88, bounds
        reveal(retry)
        ui.tap(retry)
        assert message not in ui.texts(), ui.texts()
        if args.initial:
            assert 'PRE-RUN CHECKS' in ui.texts(), ui.texts()
        reveal('Back')
        ui.tap('Back')
        assert 'Start run' in ui.texts(), ui.texts()
        ui.shot('returned-'+scale)
        report['journeys'].append(scale)
        print('Pre-run recovery passed at '+scale, flush=True)
    report['passed'] = True
finally:
    call('shell', 'am', 'force-stop', 'dev.wilson.pacewatch')
    for key, value in original.items():
        if value == 'null':
            call('shell', 'settings', 'delete', 'system', key)
        else:
            call('shell', 'settings', 'put', 'system', key, value)
    (ui.OUT/'results.json').write_text(json.dumps(report, indent=2)+'\n', encoding='utf-8')
