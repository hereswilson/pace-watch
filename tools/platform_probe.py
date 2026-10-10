"""Opt-in platform acceptance on a disposable Wear OS emulator. No physical devices.
Build/install debug and androidTest APKs first. Results and screenshots stay under build/.
"""
import argparse
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import time
import uuid

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument('--serial', required=True)
parser.add_argument('--mode', choices=['workout', 'api30', 'pressure', 'rejection', 'lost-response', 'stalled-response', 'stalled-request', 'hidden-completion', 'distance-goal', 'sustained-outage', 'finish-write', 'preparation-failure', 'start-failure', 'matrix', 'permissions', 'capabilities', 'design'], required=True)
parser.add_argument('--font-scale', choices=['1.0', '1.3', '2.0'], help='Ordinary finish-write layout only')
args = parser.parse_args()
if args.font_scale and args.mode != 'finish-write': parser.error('--font-scale is for finish-write')
adb = os.environ.get('ADB') or shutil.which('adb')
if not adb: raise SystemExit('Set ADB or put adb on PATH')
package = 'dev.wilson.pacewatch'
out = root / 'build/verification/platform'
if args.mode == 'api30': out = out / 'api30' / str(time.time_ns())
if args.mode == 'finish-write': out = out / 'finish-write' / str(time.time_ns())
out.mkdir(parents=True, exist_ok=True)
(out / (args.mode + ".json")).unlink(missing_ok=True)

def call(*words, binary=False):
    return subprocess.check_output([adb, '-s', args.serial, *words], text=not binary, encoding=None if binary else 'utf-8', timeout=180)

if call('shell', 'getprop', 'ro.kernel.qemu').strip() != '1': raise SystemExit('Emulator only')
if 'feature:android.hardware.type.watch' not in call('shell','pm','list','features'): raise SystemExit('Watch emulator required')

def setting(table, name, value=None):
    if value is None: return call('shell','settings','get',table,name).strip()
    return call('shell','settings',*(['delete',table,name] if value == 'null' else ['put',table,name,value]))

def instrument(method, test_class='PlatformFlowProbe', **extras):
    words = ['shell','am','instrument','-w','-e','class',f'{package}.{test_class}#{method}', '-e','notAnnotation',f'{package}.Diagnostic']
    for key, value in extras.items(): words += ['-e',key,str(value)]
    text = call(*words, f'{package}.test/androidx.test.runner.AndroidJUnitRunner')
    name = extras.get('matrixLabel', method)
    (out / (name+'.txt')).write_text(text, encoding='utf-8')
    if 'OK (1 test)' not in text: raise RuntimeError(f'{name} failed; inspect {out / (name+".txt")}')
    print(name + ': passed', flush=True)

def fetch(name):
    data = call('exec-out','run-as',package,'cat','files/platform-probe/'+name,binary=True)
    if name.endswith('.png'): assert data.startswith(b'\x89PNG\r\n\x1a\n'), 'Invalid screenshot: '+name
    (out/name).write_bytes(data)
    return data

if args.mode == 'preparation-failure':
    for awaited in ['true', 'false']:
        for completed in ['true', 'false']:
            instrument('cancelledPreparationCanRetryAfterMissingEndResponse',
                       test_class='PreparationFailureProbe', awaited=awaited, completePlatform=completed,
                       matrixLabel='preparation-'+awaited+'-'+completed)
    instrument('cancelledPreparationCanRetryAfterMissingEndResponse',
               test_class='PreparationFailureProbe', settled='true',
               matrixLabel='preparation-already-ended')
elif args.mode == 'start-failure':
    for lost, label in [('false', 'rejected'), ('true', 'lost')]:
        instrument('rejectedOrUnconfirmedStartRemainsRecoverable', test_class='StartFailureProbe',
                   loseResponse=lost, matrixLabel='start-'+label)
        fetch('start-'+label+'.json')
elif args.mode == 'finish-write':
    original_font = setting('system', 'font_scale')
    try:
        if args.font_scale: setting('system', 'font_scale', args.font_scale)
        instrument('realWorkoutSurvivesAmbientBackgroundAndRecreation', pressureAction='save-write', matrixLabel='finish-write-retry')
        report = json.loads(fetch('finish-write-retry.json'))
        for scene, count in report['captureCounts'].items():
            assert scene in ('finish-confirm', 'finish-write-error') and 1 <= count <= 24
            for page in range(count): fetch(scene + ('' if page == 0 else '-page'+str(page)) + '.png')
        print('Finish-write evidence: '+str(out), flush=True)
    finally:
        setting('system', 'font_scale', original_font)
elif args.mode == 'sustained-outage':
    instrument('realWorkoutSurvivesAmbientBackgroundAndRecreation', pressureAction='outage', matrixLabel='sustained-outage')
    fetch('sustained-outage.json')
    instrument('realWorkoutSurvivesAmbientBackgroundAndRecreation', pressureAction='outage', failLocalSave='true', matrixLabel='sustained-outage-write-retry')
    fetch('sustained-outage-write-retry.json')
    for scene in ['outage-recovery', 'outage-confirm', 'outage-write-error']: fetch(scene+'.png')
elif args.mode == 'distance-goal':
    for reject, label in [('true', 'rejected'), ('false', 'stalled')]:
        instrument('realWorkoutSurvivesAmbientBackgroundAndRecreation', pressureAction='goal',
                   rejectRequest=reject, matrixLabel='distance-goal-'+label)
        fetch('distance-goal-'+label+'.json')
elif args.mode == 'hidden-completion':
    for action in ['finish', 'discard', 'pause', 'resume']:
        instrument('realWorkoutSurvivesAmbientBackgroundAndRecreation', pressureAction=action,
                   loseResponse='true', stallResponse='true', suppressCallbacks='true',
                   matrixLabel='hidden-completion-'+action)
        fetch('hidden-completion-'+action+'.json')
elif args.mode == 'stalled-request':
    for action in ['pause', 'resume', 'finish', 'discard']:
        instrument('realWorkoutSurvivesAmbientBackgroundAndRecreation', pressureAction=action,
                   stallRequest='true', matrixLabel='stalled-request-'+action)
        fetch('stalled-request-'+action+'.json')
elif args.mode == 'stalled-response':
    for action in ['pause', 'resume', 'finish', 'discard']:
        instrument('realWorkoutSurvivesAmbientBackgroundAndRecreation', pressureAction=action,
                   loseResponse='true', stallResponse='true', matrixLabel='stalled-response-'+action)
        fetch('stalled-response-'+action+'.json')
elif args.mode == 'lost-response':
    for action in ['finish', 'discard', 'pause', 'resume']:
        instrument('realWorkoutSurvivesAmbientBackgroundAndRecreation', pressureAction=action,
                   loseResponse='true', matrixLabel='lost-response-'+action)
        fetch('lost-response-'+action+'.json')
elif args.mode == 'rejection':
    for action in ['pause', 'resume', 'finish', 'discard']:
        instrument('realWorkoutSurvivesAmbientBackgroundAndRecreation', pressureAction=action,
                   rejectRequest='true', matrixLabel='rejection-'+action)
        fetch('rejection-'+action+'.json')
elif args.mode == 'pressure':
    for action in ['pause', 'resume', 'finish', 'discard']:
        instrument('realWorkoutSurvivesAmbientBackgroundAndRecreation', pressureAction=action, matrixLabel='pressure-'+action)
        fetch('pressure-'+action+'.json')
elif args.mode == 'api30':
    import hashlib
    if call('shell','getprop','ro.build.version.sdk').strip() != '30':
        raise RuntimeError('This compatibility contract requires the API 30 Wear image')
    battery = call('shell','dumpsys','battery')
    if 'UPDATES STOPPED' in battery:
        raise RuntimeError('Existing battery override retained; reset it before this matrix')
    if 'RunService' in call('shell','dumpsys','activity','services',package):
        raise RuntimeError('Existing recording service must not be interrupted')
    artifacts = {}
    for pkg, path in [(package, root/'app/build/outputs/apk/debug/app-debug.apk'),
                      (package+'.test', root/'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk')]:
        installed = call('shell','pm','path',pkg).strip().removeprefix('package:')
        expected = hashlib.sha256(path.read_bytes()).hexdigest()
        if call('shell','sha256sum',installed).split()[0] != expected:
            raise RuntimeError('Installed APK does not match the selected local artifact')
        artifacts[pkg] = expected
    (out/'artifacts.json').write_text(json.dumps({
        'installedSha256': artifacts,
        'fingerprint': call('shell','getprop','ro.build.fingerprint').strip(),
        'batteryBefore': battery,
    },indent=2),encoding='utf-8')
    developer = setting('global','development_settings_enabled')
    def broadcast(action):
        return call('shell','am','broadcast','-a',action,'com.google.android.wearable.healthservices')
    reports = []
    try:
        setting('global','development_settings_enabled','1')
        broadcast('whs.USE_SYNTHETIC_PROVIDERS')
        broadcast('whs.synthetic.user.START_RUNNING')
        call('shell','dumpsys','battery','unplug')
        instrument('inspectNativeLocationsThroughProductionAdapter',test_class='LegacyLocationProbe',
                   unknownAccuracy='true',matrixLabel='provider-unknown-accuracy')
        fetch('location-inspection.json')
        for charging in [False, True]:
            call('shell','dumpsys','battery','reset' if charging else 'unplug')
            label = 'charging' if charging else 'unplugged'
            (out/(label+'-battery.txt')).write_text(call('shell','dumpsys','battery'),encoding='utf-8')
            instrument('realWorkoutSurvivesAmbientBackgroundAndRecreation',unknownAccuracy='true',
                       chargingOverlay=str(charging).lower(),matrixLabel=label)
            data = fetch('workout.json')
            (out/(label+'-workout.json')).write_bytes(data)
            reports.append(json.loads(data) | {'label':label})
        (out/'api30.json').write_text(json.dumps(reports,indent=2),encoding='utf-8')
        print('API 30 evidence: '+str(out),flush=True)
    finally:
        broadcast('whs.synthetic.user.STOP_EXERCISE')
        broadcast('whs.USE_SENSOR_PROVIDERS')
        call('shell','dumpsys','battery','reset')
        setting('global','development_settings_enabled',developer)
        services = call('shell','dumpsys','activity','services',package)
        (out/'cleanup.txt').write_text(services+'\n'+call('shell','dumpsys','battery'),encoding='utf-8')
        if 'RunService' in services:
            raise RuntimeError('Probe cleanup left a recording service; inspect retained evidence')
elif args.mode == 'workout':
    instrument('realWorkoutSurvivesAmbientBackgroundAndRecreation')
    fetch('workout.json')
elif args.mode == 'capabilities':
    # Same synthetic-provider protocol used by Android Studio's Wear Health Services panel.
    uri = 'content://com.google.android.wearable.healthservices.dev.synthetic/synthetic_config'
    original = call('shell','content','query','--uri',uri).strip()
    if original != 'No result found.':
        raise RuntimeError('Capability probe requires the default empty synthetic configuration; existing overrides retained')
    try:
        call('shell','content','update','--uri',uri,'--bind','HEART_RATE_BPM:b:false')
        actual = call('shell','content','query','--uri',uri)
        if not re.search(r'data_type=HEART_RATE_BPM, is_enabled=false',actual):
            raise RuntimeError('Synthetic provider did not disable heart capability')
        instrument('realWorkoutSurvivesAmbientBackgroundAndRecreation',noSensor='true')
        report = json.loads(fetch('workout.json'))
        assert report['noSensor'] and report['heartCount'] == 0
        (out/'capabilities.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')
    finally:
        # The precondition above guarantees this probe created the entire override configuration.
        call('shell','content','delete','--uri',uri)
        assert call('shell','content','query','--uri',uri).strip() == original
elif args.mode == 'permissions':
    heart_permission = 'health.READ_HEART_RATE' if int(call('shell','getprop','ro.build.version.sdk').strip()) >= 36 else 'BODY_SENSORS'
    permissions = ['ACCESS_FINE_LOCATION','ACCESS_COARSE_LOCATION','ACTIVITY_RECOGNITION',heart_permission,'POST_NOTIFICATIONS']
    dump = call('shell','dumpsys','package',package)
    original = {}
    for permission in permissions:
        match = re.search(re.escape('android.permission.'+permission)+r': granted=(true|false)(?:, flags=\[([^\]]*)\])?',dump)
        if not match: raise RuntimeError('Cannot snapshot '+permission)
        original[permission] = (match.group(1)=='true',match.group(2) or '')
    try:
        call('shell','am','force-stop',package)
        for permission in permissions: call('shell','pm','grant',package,'android.permission.'+permission)
        for permission in permissions[:2]:
            call('shell','pm','revoke',package,'android.permission.'+permission)
            call('shell','pm','clear-permission-flags',package,'android.permission.'+permission,'user-set','user-fixed')
        instrument('requiredPermissionDenialExplainsRecovery')
        for permission in permissions[:2]:
            call('shell','pm','set-permission-flags',package,'android.permission.'+permission,'user-set','user-fixed')
        instrument('permanentDenialProvidesSystemSettingsRecovery')
        for permission in permissions[:2]: call('shell','pm','grant',package,'android.permission.'+permission)
        instrument('disabledSystemLocationDoesNotStartRecording')
        call('shell','pm','revoke',package,'android.permission.'+heart_permission)
        call('shell','pm','revoke',package,'android.permission.POST_NOTIFICATIONS')
        instrument('realWorkoutSurvivesAmbientBackgroundAndRecreation',noHeart='true')
        (out/'workout-without-heart.json').write_bytes(fetch('workout.json'))
        for permission in permissions: call('shell','pm','grant',package,'android.permission.'+permission)
        token = str(uuid.uuid4())
        with (out/'permission-revocation.txt').open('w',encoding='utf-8') as log:
            process = subprocess.Popen([adb,'-s',args.serial,'shell','am','instrument','-w','-e','class',package+'.PlatformFlowProbe#realWorkoutSurvivesAmbientBackgroundAndRecreation','-e','notAnnotation',package+'.Diagnostic','-e','revokeToken',token,package+'.test/androidx.test.runner.AndroidJUnitRunner'],stdout=log,stderr=subprocess.STDOUT)
            deadline = time.monotonic()+70
            ready = False
            while time.monotonic() < deadline and process.poll() is None:
                result = subprocess.run([adb,'-s',args.serial,'exec-out','run-as',package,'cat','files/platform-probe/revoke-ready.json'],capture_output=True,timeout=10)
                if result.returncode == 0:
                    try: ready = json.loads(result.stdout).get('token') == token
                    except ValueError: pass
                if ready: break
                time.sleep(.5)
            if not ready:
                process.wait(timeout=100)
                raise RuntimeError('Revocation fixture did not create a committed checkpoint')
            call('shell','pm','revoke',package,'android.permission.ACCESS_FINE_LOCATION')
            process.wait(timeout=30)
        if 'Process crashed' not in (out/'permission-revocation.txt').read_text(encoding='utf-8'):
            raise RuntimeError('Expected process termination after real permission revocation')
        instrument('recoverAfterPermissionRevocation',revokeToken=token)
        fetch('permission-recovery.json')
        (out/'permissions.json').write_text(json.dumps({'passed':True,'cases':['denial','permanent-denial-settings','system-location-off','workout-without-heart-or-notification-permission','actual-revocation-process-death-and-recovery']},indent=2)+'\n',encoding='utf-8')
    finally:
        call('shell','am','force-stop',package)
        for permission,(granted,flags) in original.items():
            full = 'android.permission.'+permission
            call('shell','pm','grant' if granted else 'revoke',package,full)
            call('shell','pm','clear-permission-flags',package,full,'user-set','user-fixed')
            for flag in ['USER_SET','USER_FIXED']:
                if flag in flags: call('shell','pm','set-permission-flags',package,full,flag.lower().replace('_','-'))
else:
    keys = [('system','font_scale'),('system','screen_off_timeout'),('secure','enabled_accessibility_services'),('secure','accessibility_enabled')]
    original = {key:setting(*key) for key in keys}
    sizes = call('shell','wm','size')
    densities = call('shell','wm','density')
    old_size = re.search(r'Override size: (\d+x\d+)',sizes)
    old_density = re.search(r'Override density: (\d+)',densities)
    results = []
    try:
        setting('system','screen_off_timeout','600000')
        setting('secure','accessibility_enabled','0')
        call('shell','wm','density','320')
        for width in [192,227]:
            call('shell','wm','size',f'{width*2}x{width*2}')
            for font in (['1.3'] if args.mode == 'design' else ['1.0','1.24','1.3']):
                setting('system','font_scale',font)
                label = f'round-{width}-font-{font.replace(".","-")}'
                if args.mode == 'design': label = 'design-'+label
                instrument('materialDesignFlows' if args.mode == 'design' else 'accessibleScreenMatrix',matrixLabel=label)
                result = json.loads(fetch(label+'.json'))
                assert result['widthDp'] == width, result
                assert abs(result['fontScale']-float(font)) < .001, result
                results.append(result | {'label':label})
                for scene in result.get('scenes',['running','paused','save','discard','long-title']): fetch(label+'-'+scene+'.png')
        if args.mode != 'design':
            # Actual TalkBack service plus accessibility-focus/activation journey, not only labels.
            setting('secure','enabled_accessibility_services','com.google.android.marvin.talkback/.TalkBackService')
            setting('secure','accessibility_enabled','1')
            time.sleep(3)
            instrument('accessibleScreenMatrix',matrixLabel='talkback',talkback='true')
            results.append(json.loads(fetch('talkback.json')) | {'label':'talkback'})
            for scene in ['running','paused','save','discard','long-title']: fetch('talkback-'+scene+'.png')
        (out/(args.mode+'.json')).write_text(json.dumps(results,indent=2)+'\n',encoding='utf-8')
    finally:
        call('shell','am','force-stop',package)
        call('shell','wm','size',old_size.group(1) if old_size else 'reset')
        call('shell','wm','density',old_density.group(1) if old_density else 'reset')
        for key,value in original.items(): setting(*key,value)
