"""API30 emulator-only Binder outage through ordinary optimized-release UI."""
import hashlib,json,os,sys,time
from pathlib import Path
root=Path(__file__).resolve().parents[1];sys.path.insert(0,str(root))
import review_ui as u
u.SERIAL='emulator-5558'
assert u.adb('shell','getprop','ro.kernel.qemu').strip()==b'1'
assert u.adb('shell','getprop','ro.build.version.sdk').strip()==b'30'
assert u.adb('shell','id','-u').strip()==b'0'
assert b'RunService' not in u.adb('shell','dumpsys','activity','services','dev.wilson.pacewatch')
u.OUT=root/'build/verification/optimized-timeout-ui';u.OUT.mkdir(parents=True,exist_ok=True)
apk=root/'app/build/outputs/apk/release/app-release.apk'
assert b'Success' in u.adb('install','-r','-g',str(apk))
original=u.adb('shell','settings','get','system','screen_off_timeout').decode().strip()
report={'passed':False,'appSha256':hashlib.sha256(apk.read_bytes()).hexdigest(),'scope':'Optimized production app on API30 emulator, actual Health Services process suspension followed by restoration. No physical device or account.'}
pid=None
try:
    u.adb('shell','settings','put','system','screen_off_timeout','600000')
    u.adb('shell','input','keyevent','224')
    u.adb('shell','am','start','-n','dev.wilson.pacewatch/.MainActivity')
    u.tap('Start run')
    assert 'Start this run?' in u.texts(),u.texts()
    pid=u.adb('shell','pidof','com.google.android.wearable.healthservices').decode().strip()
    assert pid.isdigit(),pid
    assert b'com.google.android.wearable.healthservices' in u.adb('shell','cat',f'/proc/{pid}/cmdline')
    u.adb('shell','kill','-STOP',pid)
    assert 'T' in u.adb('shell','cat',f'/proc/{pid}/status').decode().split('State:')[1].splitlines()[0]
    started=time.monotonic();u.tap('Start')
    deadline=started+35
    error='Watch sensors did not respond. Try again.'
    while time.monotonic()<deadline:
        labels=u.texts()
        if error in labels:break
        time.sleep(.5)
    else:raise AssertionError(labels)
    report['errorObservedAfterSeconds']=round(time.monotonic()-started,2)
    report['errorLabels']=labels
    report['serviceStateAtError']=u.adb('shell','cat',f'/proc/{pid}/status').decode().split('State:')[1].splitlines()[0].strip()
    assert report['serviceStateAtError'].startswith('T')
    assert 'Start run' in labels
    assert 'Checking watch sensors...' not in labels
    assert b'RunService' not in u.adb('shell','dumpsys','activity','services','dev.wilson.pacewatch')
    u.shot('timeout-error')
    u.adb('shell','kill','-CONT',pid);pid=None
    # Inspect restored service, then actually retry the failed recording start.
    u.reveal('Pre-run checks');u.tap('Pre-run checks')
    deadline=time.monotonic()+30
    while time.monotonic()<deadline:
        labels=u.texts()
        if 'PRE-RUN CHECKS' in labels:break
        time.sleep(.5)
    else:raise AssertionError(labels)
    u.shot('restored-checks')
    report['restoredLabels']=labels
    u.reveal('Back');u.tap('Back')
    u.tap('Start run')
    if 'Start this run?' in u.texts():u.tap('Start')
    deadline=time.monotonic()+30
    while time.monotonic()<deadline:
        labels=u.texts()
        if 'Pause' in labels:break
        time.sleep(.5)
    else:raise AssertionError(labels)
    assert error not in labels
    report['retryRunningLabels']=labels;u.shot('retry-running')
    u.tap('Pause');u.reveal('Finish & save');u.tap('Finish & save');u.tap('Save')
    deadline=time.monotonic()+20
    while time.monotonic()<deadline:
        labels=u.texts()
        if 'SAVED ON WATCH' in labels:break
        time.sleep(.5)
    else:raise AssertionError(labels)
    report['retrySavedLabels']=labels;u.shot('retry-saved')
    assert b'RunService' not in u.adb('shell','dumpsys','activity','services','dev.wilson.pacewatch')
    report['passed']=True
    print(json.dumps(report,indent=2),flush=True)
finally:
    if pid is not None:u.adb('shell','kill','-CONT',pid)
    u.adb('shell','settings','put','system','screen_off_timeout',original)
    (u.OUT/'result.json').write_text(json.dumps(report,indent=2)+'\n')
    u.adb('unroot')
