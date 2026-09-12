"""Ten cold-process launches on an explicitly selected Wear emulator, retaining every sample."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import statistics
import subprocess

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument('--serial', required=True)
args = parser.parse_args()
adb = os.environ.get('ADB') or shutil.which('adb')
if not adb:
    raise SystemExit('Set ADB or add adb to PATH')
package = 'dev.wilson.pacewatch'

def call(*words):
    return subprocess.check_output([adb, '-s', args.serial, *words], text=True, timeout=90)

if call('shell', 'getprop', 'ro.kernel.qemu').strip() != '1':
    raise SystemExit('Emulator only')
if 'feature:android.hardware.type.watch' not in call('shell', 'pm', 'list', 'features'):
    raise SystemExit('Wear emulator required')
if '.platform.RunService' in call('shell', 'dumpsys', 'activity', 'services', package):
    raise SystemExit('Existing recorder/preparation service must be left undisturbed')
apk = root / 'app/build/outputs/apk/release/app-release.apk'
if 'Success' not in call('install', '-r', '-g', str(apk)):
    raise SystemExit('Release installation failed')
if re.search(r'\bDEBUGGABLE\b', call('shell', 'dumpsys', 'package', package)):
    raise SystemExit('Non-debuggable release runtime required')
out = root / 'build/verification/startup'
out.mkdir(parents=True, exist_ok=True)
report = {
    'serial': args.serial,
    'sdk': call('shell', 'getprop', 'ro.build.version.sdk').strip(),
    'product': call('shell', 'getprop', 'ro.product.name').strip(),
    'screenSize': call('shell', 'wm', 'size').strip(),
    'screenDensity': call('shell', 'wm', 'density').strip(),
    'fontScale': call('shell', 'settings', 'get', 'system', 'font_scale').strip(),
    'releaseApkSha256': hashlib.sha256(apk.read_bytes()).hexdigest(),
    'debuggable': False,
    'metric': 'cold-process initial display, am start -S -W TotalTime',
    'budgetsMs': {'median': 1500, 'p90': 2500, 'maximum': 3000},
    'samplesMs': [],
    'passed': False,
}
def save():
    (out / 'results.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
save()
for run in range(1, 11):
    call('shell', 'input', 'keyevent', 'KEYCODE_WAKEUP')
    result = call('shell', 'am', 'start', '-S', '-W', '-n', package + '/.MainActivity')
    (out / f'run-{run}.txt').write_text(result, encoding='utf-8')
    match = re.search(r'^TotalTime:\s*(\d+)\s*$', result, re.MULTILINE)
    if not match or 'Status: ok' not in result or 'LaunchState: COLD' not in result:
        raise SystemExit(f'Launch {run} did not establish a successful cold start; inspect its output')
    report['samplesMs'].append(int(match.group(1)))
    save()
    print(f'Launch {run}: {match.group(1)} ms', flush=True)
values = sorted(report['samplesMs'])
report['observedMs'] = {'median': statistics.median(values), 'p90': values[8], 'maximum': values[-1]}
report['passed'] = all(report['observedMs'][key] <= value for key, value in report['budgetsMs'].items())
save()
if not report['passed']:
    raise SystemExit('Startup budget failed; inspect results.json before changing implementation')
print('All startup budgets passed', flush=True)
