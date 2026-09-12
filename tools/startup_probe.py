"""Ten cold-process launches on an explicitly selected Wear emulator, retaining every sample."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import time
import subprocess
from startup_metrics import fully_drawn, summarize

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
    'metric': 'cold-process initial display, force-stop then am start -W TotalTime',
    'budgetsMs': {'median': 1500, 'p90': 2500, 'maximum': 3000},
    'samplesMs': [],
    'fullyDrawnSamplesMs': [],
    'fullyDrawnBudgetsMs': {'median': 1500, 'p90': 2500, 'maximum': 3000},
    'passed': False,
}
def save():
    (out / 'results.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
save()
def timing_lines():
    return call('logcat', '-d', '-v', 'epoch', '-s', 'ActivityTaskManager:I', '*:S').splitlines()

for run in range(1, 11):
    call('shell', 'input', 'keyevent', 'KEYCODE_WAKEUP')
    call('shell', 'am', 'force-stop', package)
    baseline = set(timing_lines())
    result = call('shell', 'am', 'start', '-W', '-n', package + '/.MainActivity')
    (out / f'run-{run}.txt').write_text(result, encoding='utf-8')
    match = re.search(r'^TotalTime:\s*(\d+)\s*$', result, re.MULTILINE)
    if not match or 'Status: ok' not in result or 'LaunchState: COLD' not in result:
        raise SystemExit(f'Launch {run} did not establish a successful cold start; inspect its output')
    report['samplesMs'].append(int(match.group(1)))
    save()
    deadline = time.monotonic() + 10
    sample = None
    while time.monotonic() < deadline:
        sample = fully_drawn(timing_lines(), baseline)
        if sample is not None:
            break
        time.sleep(.1)
    if sample is None:
        raise SystemExit(f'Launch {run} has no fresh fully-drawn event')
    line, duration = sample
    (out / f'fully-drawn-{run}.txt').write_text(line + '\n', encoding='utf-8')
    report['fullyDrawnSamplesMs'].append(duration)
    save()
    print(f'Launch {run}: initial {match.group(1)} ms, fully drawn {duration} ms', flush=True)
report['observedMs'] = summarize(report['samplesMs'])
report['fullyDrawnObservedMs'] = summarize(report['fullyDrawnSamplesMs'])
report['passed'] = all(report['observedMs'][key] <= value for key, value in report['budgetsMs'].items()) and all(report['fullyDrawnObservedMs'][key] <= value for key, value in report['fullyDrawnBudgetsMs'].items())
save()
if not report['passed']:
    raise SystemExit('Startup budget failed; inspect results.json before changing implementation')
print('All startup budgets passed', flush=True)
