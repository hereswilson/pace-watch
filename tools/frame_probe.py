"""Controlled Settings scrolling on the existing release Wear emulator app; changes no preferences."""
import argparse
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument('--serial', required=True)
args = parser.parse_args()
adb = os.environ.get('ADB') or shutil.which('adb')
if not adb:
    raise SystemExit('Set ADB or add adb to PATH')
package = 'dev.wilson.pacewatch'

def call(*words):
    return subprocess.check_output([adb, '-s', args.serial, *map(str, words)], encoding='utf-8', timeout=90)

if call('shell', 'getprop', 'ro.kernel.qemu').strip() != '1':
    raise SystemExit('Emulator only')
if 'feature:android.hardware.type.watch' not in call('shell', 'pm', 'list', 'features'):
    raise SystemExit('Wear emulator required')
if re.search(r'\bDEBUGGABLE\b', call('shell', 'dumpsys', 'package', package)):
    raise SystemExit('Install the non-debuggable release first')
if '.platform.RunService' in call('shell', 'dumpsys', 'activity', 'services', package):
    raise SystemExit('Existing recorder/preparation service must be left undisturbed')
size = call('shell', 'wm', 'size')
width, height = map(int, re.findall(r'(\d+)x(\d+)', size)[-1])
call('shell', 'input', 'keyevent', 'KEYCODE_WAKEUP')
call('shell', 'am', 'start', '-S', '-W', '-n', package + '/.MainActivity')

def ui():
    call('shell', 'uiautomator', 'dump', '/sdcard/pace-frame.xml')
    try:
        raw = call('shell', 'cat', '/sdcard/pace-frame.xml')
    finally:
        call('shell', 'rm', '-f', '/sdcard/pace-frame.xml')
    tree = ET.fromstring(raw)
    if not any(n.get('package') == package for n in tree.iter('node')):
        raise RuntimeError('Pace Watch is not the foreground UI')
    return tree

def swipe(up=True):
    top, bottom = int(height * .25), int(height * .73)
    call('shell', 'input', 'swipe', width // 2, bottom if up else top,
         width // 2, top if up else bottom, 400)

def click(label):
    for _ in range(8):
        tree = ui()
        parents = {child: parent for parent in tree.iter() for child in parent}
        for node in tree.iter('node'):
            if node.get('text') != label:
                continue
            while node is not None and node.get('clickable') != 'true':
                node = parents.get(node)
            if node is None or node.get('enabled') != 'true':
                continue
            bounds = list(map(int, re.findall(r'-?\d+', node.get('bounds', ''))))
            if len(bounds) == 4:
                left, top, right, bottom = bounds
                if 0 <= top < bottom <= height and 0 <= left < right <= width:
                    call('shell', 'input', 'tap', (left + right) // 2, (top + bottom) // 2)
                    return
        swipe()
    raise RuntimeError('Cannot reach ' + label)

click('Settings')
def layout(tree):
    return [(n.get('text'), n.get('bounds')) for n in tree.iter('node') if n.get('text')]
before = layout(ui())
swipe()
after = layout(ui())
if before == after:
    raise SystemExit('The workload did not demonstrate content scrolling')
swipe(False)
for _ in range(2):
    swipe(); swipe(False)
out = root / 'build/verification/frames'
out.mkdir(parents=True, exist_ok=True)
report = {
    'serial': args.serial, 'sdk': call('shell', 'getprop', 'ro.build.version.sdk').strip(),
    'screenSize': size.strip(), 'screenDensity': call('shell', 'wm', 'density').strip(),
    'fontScale': call('shell', 'settings', 'get', 'system', 'font_scale').strip(),
    'workload': 'Settings: ten 400ms up/down gesture pairs per repetition after warm-up',
    'budgets': {'minimumFrames': 100, 'p95Ms': 34, 'jankPercent': 10}, 'runs': [], 'passed': False,
}
base = call('shell', 'pm', 'path', package).splitlines()[0].removeprefix('package:')
if not base.startswith('/data/app/') or not base.endswith('/base.apk'):
    raise SystemExit('Unexpected installed APK path')
report['installedApkSha256'] = call('shell', 'sha256sum', base).split()[0]
def save():
    (out / 'results.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
save()
for repetition in range(1, 4):
    call('shell', 'dumpsys', 'gfxinfo', package, 'reset')
    for _ in range(10):
        swipe(); swipe(False)
    raw = call('shell', 'dumpsys', 'gfxinfo', package, 'framestats')
    (out / f'run-{repetition}.txt').write_text(raw, encoding='utf-8')
    def number(pattern):
        match = re.search(pattern, raw, re.MULTILINE)
        if not match:
            raise RuntimeError('Missing frame statistic: ' + pattern)
        return int(match.group(1))
    frames = number(r'^Total frames rendered:\s*(\d+)')
    janky = number(r'^Janky frames:\s*(\d+)')
    p95 = number(r'^95th percentile:\s*(\d+)ms')
    value = {'frames': frames, 'jankyFrames': janky, 'jankPercent': janky * 100 / max(1, frames), 'p95Ms': p95}
    value['passed'] = frames >= 100 and p95 <= 34 and value['jankPercent'] <= 10
    report['runs'].append(value)
    save()
    print(f'Repetition {repetition}: {value}', flush=True)
report['passed'] = all(r['passed'] for r in report['runs'])
save()
if not report['passed']:
    raise SystemExit('Frame budget failed; retain evidence and investigate before changing thresholds')
print('All frame budgets passed', flush=True)
