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
mode = parser.add_mutually_exclusive_group()
mode.add_argument('--initial', action='store_true')
mode.add_argument('--unavailable', action='store_true')
mode.add_argument('--cue-results', action='store_true')
parser.add_argument('--font-scale', choices=('1.0', '1.3', '2.0'), action='append')
args = parser.parse_args()
scales = args.font_scale or ['1.0', '1.3', '2.0']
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
ui.OUT = root/('build/verification/readiness-cue-results-ui' if args.cue_results else 'build/verification/readiness-unavailable-ui' if args.unavailable else 'build/verification/readiness-initial-recovery-ui' if args.initial else 'build/verification/readiness-recovery-ui')
ui.OUT.mkdir(parents=True, exist_ok=True)
original = {key: call('shell', 'settings', 'get', 'system', key) for key in ('font_scale', 'screen_off_timeout')}
original_screensaver = call('shell', 'settings', 'get', 'secure', 'screensaver_enabled')
original_stay_awake = call('shell', 'settings', 'get', 'global', 'stay_on_while_plugged_in')

def reveal(label):
    # Enlarged readiness text needs more than the legacy helper's eight swipes.
    for _ in range(20):
        if label in ui.texts():
            return
        ui.swipe()
    raise AssertionError((label, ui.texts()))

def readable(labels, height, up=False):
    # Require full text bounds inside the round screen's central area before capture/tap.
    for _ in range(40):
        nodes = list(ui.hierarchy().iter('node'))
        matches = [next((n for n in nodes if n.get('text') == label), None) for label in labels]
        if all(n is not None for n in matches):
            bounds = [list(map(int, re.findall(r'\d+', n.get('bounds')))) for n in matches]
            if all(b[1] >= height*.12 and b[3] <= height*.88 for b in bounds):
                return bounds
        distance = 80
        direction_up = up
        if all(n is not None for n in matches):
            center = (min(b[1] for b in bounds) + max(b[3] for b in bounds))/2
            direction_up = center < height/2
            # Account for gesture slop; fine positioning avoids skipping a tall row's fit window.
            distance = max(40, min(150, round(abs(center-height/2)) + 18))
        start = 220 if direction_up else 350
        end = start + distance if direction_up else start - distance
        ui.adb('shell', 'input', 'swipe', '249', str(start), '249', str(end), '400')
    raise AssertionError((labels, ui.texts()))
report = {'passed': False, 'apkSha256': hashlib.sha256(apk.read_bytes()).hexdigest(), 'fontScales': scales, 'journeys': [], 'scope': ('Synthetic cue failure/retry with production outcome wording' if args.cue_results else 'Synthetic unavailable capabilities and cue failure/retry' if args.unavailable else 'Synthetic initial pre-run failure and retry' if args.initial else 'Synthetic pre-run refresh failure and retry') + ' through production UI; no real sensors or account', 'size': call('shell','wm','size'), 'density': call('shell','wm','density')}
try:
    call('shell', 'settings', 'put', 'secure', 'screensaver_enabled', '0')
    call('shell', 'settings', 'put', 'global', 'stay_on_while_plugged_in', '7')
    report['chargingScreensaverSuppressedForStaticReview'] = True
    report['stayAwakeWhilePluggedInForStaticReview'] = True
    call('shell', 'settings', 'put', 'system', 'screen_off_timeout', '600000')
    height = int(re.findall(r'(\d+)x(\d+)', report['size'])[-1][1])
    for scale in scales:
        call('shell', 'settings', 'put', 'system', 'font_scale', scale)
        if args.unavailable or args.cue_results:
            if not args.cue_results:
                ui.launch('readiness-unavailable')
                pairs = [
                    ('Watch location', 'Enable Location in watch Settings'),
                    ('Run permissions', 'Tap GPS check or Start to grant access'),
                    ('GPS & distance', 'Not supported for running'),
                    ('Heart rate', 'Not supported'),
                    ('Vibration', 'Not available'),
                ]
                for index, pair in enumerate(pairs):
                    readable(pair, height)
                    ui.shot('capability-'+str(index)+'-'+scale)
                readable(['Back'], height)
                ui.tap('Back')
                assert 'Start run' in ui.texts(), ui.texts()
            ui.launch('readiness-unavailable')
            readable(['Test voice & vibration'], height)
            ui.tap('Test voice & vibration')
            failure = 'Failed. Check sound and speech settings.'
            readable(['Cue test', failure], height)
            ui.shot('cue-failure-'+scale)
            readable(['Test voice & vibration'], height, up=True)
            ui.tap('Test voice & vibration')
            success = 'Finished; check you heard it'
            readable(['Voice test', success], height)
            assert failure not in ui.texts(), ui.texts()
            ui.shot('cue-retry-'+scale)
            readable(['Vibration', 'Requested; check you felt it'], height)
            ui.shot('vibration-result-'+scale)
            readable(['Back'], height)
            ui.tap('Back')
            assert 'Start run' in ui.texts(), ui.texts()
            report['journeys'].append(scale)
            print('Cue recovery passed at '+scale, flush=True)
            continue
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
    if original_screensaver == 'null':
        call('shell', 'settings', 'delete', 'secure', 'screensaver_enabled')
    else:
        call('shell', 'settings', 'put', 'secure', 'screensaver_enabled', original_screensaver)
    if original_stay_awake == 'null':
        call('shell', 'settings', 'delete', 'global', 'stay_on_while_plugged_in')
    else:
        call('shell', 'settings', 'put', 'global', 'stay_on_while_plugged_in', original_stay_awake)
    for key, value in original.items():
        if value == 'null':
            call('shell', 'settings', 'delete', 'system', key)
        else:
            call('shell', 'settings', 'put', 'system', key, value)
    (ui.OUT/'results.json').write_text(json.dumps(report, indent=2)+'\n', encoding='utf-8')
