"""Guarded local Wear saved detail recovery review; fake repository, production UI."""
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
ui.OUT = root/'build/verification/detail-recovery-ui'
ui.OUT.mkdir(parents=True, exist_ok=True)
original = {key: call('shell', 'settings', 'get', 'system', key) for key in ('font_scale', 'screen_off_timeout')}
report = {'passed': False, 'apkSha256': hashlib.sha256(apk.read_bytes()).hexdigest(), 'fontScales': ['1.0', '1.3', '2.0'], 'journeys': [], 'scope': 'Synthetic route and split read failure and retry through production UI; no real recording or account', 'size': call('shell','wm','size'), 'density': call('shell','wm','density')}
try:
    call('shell', 'settings', 'put', 'system', 'screen_off_timeout', '600000')
    for scale in ('1.0', '1.3', '2.0'):
        call('shell', 'settings', 'put', 'system', 'font_scale', scale)
        for action, title in (('View route', 'RECORDED ROUTE'), ('Review splits', 'SPLIT REVIEW')):
            ui.launch('finished-detail-retry')
            ui.tap(action)
            name = action.lower().replace(' ', '-')+'-'+scale
            ui.shot('failure-'+name)
            labels = ui.texts()
            error = 'Could not load details. Try again.'
            assert error in labels, labels
            node = next(n for n in ui.hierarchy().iter('node') if n.get('text') == error)
            bounds = list(map(int, re.findall(r'\d+', node.get('bounds'))))
            height = int(re.findall(r'(\d+)x(\d+)', report['size'])[-1][1])
            assert bounds[1] >= height * .12 and bounds[3] <= height * .88, bounds
            for _ in range(12):
                if action in ui.texts():
                    break
                ui.adb('shell','input','swipe','249','160','249','360','450')
            ui.tap(action)
            assert title in ui.texts(), ui.texts()
            if action == 'Review splits':
                heading = next(n for n in ui.hierarchy().iter('node') if n.get('text') == title)
                left, top, right, bottom = map(int, re.findall(r'\d+', heading.get('bounds')))
                width, height = map(int, re.findall(r'(\d+)x(\d+)', report['size'])[-1])
                radius = min(width, height) / 2 - 4
                assert all((x-width/2)**2 + (y-height/2)**2 <= radius**2
                           for x in (left, right) for y in (top, bottom)), heading.get('bounds')
            assert error not in ui.texts()
            ui.shot('retry-'+name)
            report['journeys'].append(scale+':'+action)
            print('Detail failure/retry passed at '+name, flush=True)
    report['passed'] = True
finally:
    call('shell', 'am', 'force-stop', 'dev.wilson.pacewatch')
    for key, value in original.items():
        if value == 'null':
            call('shell', 'settings', 'delete', 'system', key)
        else:
            call('shell', 'settings', 'put', 'system', key, value)
    (ui.OUT/'results.json').write_text(json.dumps(report, indent=2)+'\n', encoding='utf-8')