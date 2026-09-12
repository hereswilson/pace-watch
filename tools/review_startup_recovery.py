"""Guarded local Wear startup recovery review; fake repository, production UI."""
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
ui.OUT = root/'build/verification/startup-recovery-ui'
ui.OUT.mkdir(parents=True, exist_ok=True)
original = {key: call('shell', 'settings', 'get', 'system', key) for key in ('font_scale', 'screen_off_timeout')}
report = {'passed': False, 'apkSha256': hashlib.sha256(apk.read_bytes()).hexdigest(), 'fontScales': [], 'scope': 'Synthetic initial-load failure and retry through production UI; no real recording or account', 'size': call('shell','wm','size'), 'density': call('shell','wm','density')}
try:
    call('shell', 'settings', 'put', 'system', 'screen_off_timeout', '600000')
    for scale in ('1.0', '1.3', '2.0'):
        call('shell', 'settings', 'put', 'system', 'font_scale', scale)
        ui.launch('ready-loading')
        labels = ui.texts()
        assert 'Loading workout' in labels, labels
        assert not any(text in labels for text in ('Free run', 'Start run', 'Retry loading')), labels
        ui.shot('loading-'+scale)
        ui.launch('ready-retry')
        labels = ui.texts()
        assert 'Workout unavailable' in labels, labels
        assert 'Start run' not in labels and 'Free run' not in labels, labels
        ui.reveal('Retry loading')
        height = int(re.findall(r'(\d+)x(\d+)', report['size'])[-1][1])
        for _ in range(8):
            node = next(n for n in ui.hierarchy().iter('node') if n.get('text') == 'Retry loading')
            bounds = list(map(int, re.findall(r'\d+', node.get('bounds'))))
            if bounds[1] >= height * .12 and bounds[3] <= height * .88:
                break
            ui.adb('shell', 'input', 'swipe', '249', '360', '249', '260', '300')
        assert bounds[1] >= height * .12 and bounds[3] <= height * .88, bounds
        ui.shot('failure-'+scale)
        ui.tap('Retry loading')
        labels = ui.texts()
        for _ in range(6):
            if 'Tempo run' in labels:
                break
            ui.adb('shell', 'input', 'swipe', '249', '150', '249', '410', '450')
            labels = ui.texts()
        assert 'Tempo run' in labels, labels
        assert 'Workout unavailable' not in labels and 'Retry loading' not in labels, labels
        ui.shot('recovered-'+scale)
        ui.reveal('Start run')
        assert 'Start run' in ui.texts()
        ui.shot('start-control-'+scale)
        report['fontScales'].append(scale)
        print('Startup loading/failure/retry passed at '+scale, flush=True)
    report['passed'] = True
finally:
    call('shell', 'am', 'force-stop', 'dev.wilson.pacewatch')
    for key, value in original.items():
        if value == 'null':
            call('shell', 'settings', 'delete', 'system', key)
        else:
            call('shell', 'settings', 'put', 'system', key, value)
    (ui.OUT/'results.json').write_text(json.dumps(report, indent=2)+'\n', encoding='utf-8')