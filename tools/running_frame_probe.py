"""Release-only native workout frame benchmark. No physical devices or account usage."""
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import argparse

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument('--serial', required=True)
parser.add_argument('--capture-failure', action='store_true', help='Capture geometry and one screenshot after the first failed window')
modes = parser.add_mutually_exclusive_group()
modes.add_argument('--settings-only', action='store_true', help='Diagnostic only: extended Settings control without recording')
modes.add_argument('--static', action='store_true', help='Diagnostic only: frozen UI after recorder shutdown')
parser.add_argument('--repetitions', type=int, choices=range(3,13), default=3)
args = parser.parse_args()
adb = os.environ.get('ADB') or shutil.which('adb')
if not adb: raise SystemExit('Set ADB')
package = 'dev.wilson.pacewatch'
def call(*words):
    return subprocess.check_output([adb, '-s', args.serial, *words], encoding='utf-8', timeout=240)
if call('shell','getprop','ro.kernel.qemu').strip() != '1': raise SystemExit('Emulator only')
if 'feature:android.hardware.type.watch' not in call('shell','pm','list','features'): raise SystemExit('Wear emulator required')
if '.platform.RunService' in call('shell','dumpsys','activity','services',package): raise SystemExit('Existing recorder must remain undisturbed')
graphics_renderer = next((line.strip() for line in call('shell','dumpsys','SurfaceFlinger').splitlines() if line.startswith('GLES:')), 'Unavailable')
apks = [root/'app/build/outputs/apk/release/app-release.apk', root/'app/build/outputs/apk/androidTest/release/app-release-androidTest.apk']
for apk in apks:
    if 'Success' not in call('install','-r','-g',str(apk)): raise SystemExit('Install failed')
out = root/'build/verification/running-frames'
out.mkdir(parents=True, exist_ok=True)
(out/'results.json').unlink(missing_ok=True)
result = call('shell','am','instrument','-w','-e','class',package+'.PlatformFlowProbe#realWorkoutSurvivesAmbientBackgroundAndRecreation','-e','runningFrames','true','-e','frameRepetitions',str(args.repetitions),'-e','staticFrames',str(args.static).lower(),'-e','settingsFrames',str(args.settings_only).lower(),'-e','captureFrameFailure',str(args.capture_failure).lower(),package+'.test/androidx.test.runner.AndroidJUnitRunner')
(out/'instrumentation.txt').write_text(result, encoding='utf-8')
states = [json.loads(m.group(1)) for m in re.finditer(r'INSTRUMENTATION_STATUS: frameState=(\{[^\r\n]*\})', result)]
(out/'display-states.json').write_text(json.dumps(states,indent=2)+'\n',encoding='utf-8')
label = 'settingsControl' if args.settings_only else 'runningFrames'
match = re.search(r'INSTRUMENTATION_STATUS: '+label+r'=(\{[^\r\n]*\})', result)
if match:
    report = json.loads(match.group(1))
    if report.get('failureScreenshotCaptured'):
        call('pull','/data/local/tmp/pace-frame-failure.png',str(out/'failure.png'))
    for i, run in enumerate(report['runs'], 1):
        (out/f'run-{i}.txt').write_text(run.pop('raw'), encoding='utf-8')
    control = re.search(r'INSTRUMENTATION_STATUS: settingsControl=(\{[^\r\n]*\})', result)
    if control and not args.settings_only:
        report['settingsControl'] = json.loads(control.group(1))
        for i, run in enumerate(report['settingsControl']['runs'], 1):
            (out/f'control-{i}.txt').write_text(run.pop('raw'), encoding='utf-8')
    accepted = len(report['runs']) == args.repetitions and all(run['frames'] >= 100 and run['p95Ms'] <= 34 and run['jankPercent'] <= 10 for run in report['runs'])
    report.update(workload='settings' if args.settings_only else 'running', graphicsRenderer=graphics_renderer, passed='OK (1 test)' in result and accepted, budgets={'minimumFrames':100,'p95Ms':34,'jankPercent':10},
                  appSha256=hashlib.sha256(apks[0].read_bytes()).hexdigest(),testSha256=hashlib.sha256(apks[1].read_bytes()).hexdigest())
    (out/'results.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')
    print(json.dumps(report,indent=2), flush=True)
if not match or not report['passed']: raise SystemExit('Running-frame probe failed; inspect '+str(out/'instrumentation.txt'))
