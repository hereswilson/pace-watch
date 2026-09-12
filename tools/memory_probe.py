"""Explicit emulator-only release replay. Uses no account/network fixture or production database."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument('--serial', required=True)
parser.add_argument('--repeats', type=int, default=3, choices=range(1, 6))
args = parser.parse_args()
adb = os.environ.get('ADB') or shutil.which('adb')
if not adb:
    raise SystemExit('Set ADB or add adb to PATH')

def call(*words):
    return subprocess.check_output([adb, '-s', args.serial, *words], text=True, timeout=600)

if call('shell', 'getprop', 'ro.kernel.qemu').strip() != '1':
    raise SystemExit('Emulator only')
if 'feature:android.hardware.type.watch' not in call('shell', 'pm', 'list', 'features'):
    raise SystemExit('Wear emulator required')
for relative in ['app/build/outputs/apk/release/app-release.apk',
                 'app/build/outputs/apk/androidTest/release/app-release-androidTest.apk']:
    if 'Success' not in call('install', '-r', '-g', str(root / relative)):
        raise SystemExit('Installation failed: ' + relative)
out = root / 'build/verification/memory'
out.mkdir(parents=True, exist_ok=True)
reports = []
(out / 'results.json').write_text('[]\n', encoding='utf-8')
(out / 'environment.json').write_text(json.dumps({
    'serial': args.serial,
    'sdk': call('shell', 'getprop', 'ro.build.version.sdk').strip(),
    'product': call('shell', 'getprop', 'ro.product.name').strip(),
    'releaseApkSha256': hashlib.sha256((root / 'app/build/outputs/apk/release/app-release.apk').read_bytes()).hexdigest(),
    'testApkSha256': hashlib.sha256((root / 'app/build/outputs/apk/androidTest/release/app-release-androidTest.apk').read_bytes()).hexdigest(),
    'repetitionsRequested': args.repeats,
}, indent=2) + '\n', encoding='utf-8')
for run in range(1, args.repeats + 1):
    result = call('shell', 'am', 'instrument', '-w', '-e', 'class',
                  'dev.wilson.pacewatch.NativeMemoryProbe', '-e', 'notAnnotation',
                  'dev.wilson.pacewatch.PlatformProbe',
                  'dev.wilson.pacewatch.test/androidx.test.runner.AndroidJUnitRunner')
    (out / f'run-{run}.txt').write_text(result, encoding='utf-8')
    match = re.search(r'INSTRUMENTATION_STATUS: memoryReport=(\{[^\r\n]*\})', result)
    if match:
        reports.append(json.loads(match.group(1)))
        (out / 'results.json').write_text(json.dumps(reports, indent=2) + '\n', encoding='utf-8')
    if 'OK (1 test)' not in result or not match:
        raise SystemExit(f'Run {run} failed; inspect {out / f"run-{run}.txt"}')
    print(f'Run {run}: passed; adapter {reports[-1]["meanAdapterMicroseconds"]:.1f} us, '
          f'heap growth {reports[-1]["maxPostWarmupHeapGrowthBytes"]} bytes, '
          f'full buffer {reports[-1]["filledBufferHeapGrowthBytes"]} bytes, '
          f'detached checkpoint {reports[-1]["detachedBatchHeapGrowthBytes"]} bytes', flush=True)
