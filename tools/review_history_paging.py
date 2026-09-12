"""Guarded local Wear history paging review; fake repository, production UI."""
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
ui.OUT = root/'build/verification/history-paging-ui'
ui.OUT.mkdir(parents=True, exist_ok=True)
original = {key: call('shell', 'settings', 'get', 'system', key) for key in ('font_scale', 'screen_off_timeout')}
report = {'passed': False, 'apkSha256': hashlib.sha256(apk.read_bytes()).hexdigest(), 'fontScales': [], 'scope': 'Synthetic 75-row saved-runs paging, read failure and retry through production UI; no real recording or account', 'size': call('shell','wm','size'), 'density': call('shell','wm','density')}
seen = set()
def reveal(label):
    for _ in range(100):
        labels = ui.texts()
        for text in labels:
            match = re.search(r'\nRun (\d+)$', text)
            if match:
                seen.add(int(match.group(1)))
        if label in labels:
            return
        ui.swipe()
    raise AssertionError('Could not reach '+label)
try:
    call('shell', 'settings', 'put', 'system', 'screen_off_timeout', '600000')
    for scale in ('1.0', '1.3', '2.0'):
        call('shell', 'settings', 'put', 'system', 'font_scale', scale)
        seen.clear()
        ui.launch('ready-history-pages')
        ui.tap('Saved runs')
        reveal('More runs')
        assert seen == set(range(50)), sorted(seen)
        ui.shot('first-page-'+scale)
        ui.tap('More runs')
        ui.shot('page-failure-'+scale)
        assert 'Could not load more runs. Try again.' in ui.texts(), ui.texts()
        node = next(n for n in ui.hierarchy().iter('node') if n.get('text') == 'Could not load more runs. Try again.')
        bounds = list(map(int, re.findall(r'\d+', node.get('bounds'))))
        height = int(re.findall(r'(\d+)x(\d+)', report['size'])[-1][1])
        assert bounds[1] >= height * .12 and bounds[3] <= height * .88, bounds
        ui.tap('More runs')
        reveal('Back')
        assert seen == set(range(75)), sorted(seen)
        assert 'More runs' not in ui.texts()
        ui.shot('last-page-'+scale)
        report['fontScales'].append(scale)
        print('History paging/failure/retry passed at '+scale, flush=True)
    report['passed'] = True
finally:
    call('shell', 'am', 'force-stop', 'dev.wilson.pacewatch')
    for key, value in original.items():
        if value == 'null':
            call('shell', 'settings', 'delete', 'system', key)
        else:
            call('shell', 'settings', 'put', 'system', key, value)
    (ui.OUT/'results.json').write_text(json.dumps(report, indent=2)+'\n', encoding='utf-8')