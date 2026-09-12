"""Guarded local Wear long split review review; fake repository, production UI."""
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
ui.OUT = root/'build/verification/long-review-ui'
ui.OUT.mkdir(parents=True, exist_ok=True)
original = {key: call('shell', 'settings', 'get', 'system', key) for key in ('font_scale', 'screen_off_timeout')}
report = {'passed': False, 'apkSha256': hashlib.sha256(apk.read_bytes()).hexdigest(), 'fontScales': ['1.0', '1.3', '2.0'], 'journeys': [], 'scope': 'Synthetic 24 sections and 12 automatic laps, fully readable row-label traversal and Back navigation through production UI; no real recording or account', 'size': call('shell','wm','size'), 'density': call('shell','wm','density')}
try:
    call('shell', 'settings', 'put', 'system', 'screen_off_timeout', '600000')
    for scale in ('1.0', '1.3', '2.0'):
        call('shell', 'settings', 'put', 'system', 'font_scale', scale)
        ui.launch('finished-long-review')
        ui.tap('Review splits')
        assert 'SPLIT REVIEW' in ui.texts()
        ui.shot('first-'+scale)
        expected = {f'Section {i:02d}' for i in range(1,25)} | {f'Auto lap {i:02d}' for i in range(1,13)}
        seen = set()
        automatic = False
        captured_automatic = False
        height = int(re.findall(r'(\d+)x(\d+)', report['size'])[-1][1])
        for step in range(240):
            tree = ui.hierarchy()
            back = False
            for node in tree.iter('node'):
                label = node.get('text', '')
                if label not in expected and label not in ('Back','AUTOMATIC LAPS'):
                    continue
                bounds = list(map(int, re.findall(r'\d+', node.get('bounds'))))
                readable = bounds[1] >= height * .12 and bounds[3] <= height * .88
                if readable and label in expected:
                    seen.add(label)
                if readable and label == 'AUTOMATIC LAPS':
                    automatic = True
                if readable and label == 'Auto lap 01' and not captured_automatic:
                    ui.shot('automatic-'+scale)
                    captured_automatic = True
                if readable and label == 'Back':
                    back = True
            if back:
                break
            ui.adb('shell','input','swipe','249','360','249','160','450')
            if step % 30 == 29:
                print(f'Long review {scale}: {len(seen)}/36 readable row labels', flush=True)
        else:
            raise AssertionError('Back not fully reachable')
        assert seen == expected, sorted(expected-seen)
        assert automatic, 'Missing readable automatic-lap heading'
        ui.shot('last-'+scale)
        ui.tap('Back')
        assert 'SAVED ON WATCH' in ui.texts(), ui.texts()
        ui.shot('summary-'+scale)
        report['journeys'].append({'fontScale':scale,'readableLabels':len(seen),'swipes':step})
        print('Long review passed at '+scale, flush=True)
    report['passed'] = True
finally:
    call('shell', 'am', 'force-stop', 'dev.wilson.pacewatch')
    for key, value in original.items():
        if value == 'null':
            call('shell', 'settings', 'delete', 'system', key)
        else:
            call('shell', 'settings', 'put', 'system', key, value)
    (ui.OUT/'results.json').write_text(json.dumps(report, indent=2)+'\n', encoding='utf-8')
