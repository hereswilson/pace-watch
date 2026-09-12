"""Drive the installed optimized release through native emulator recording and save."""
import argparse,hashlib,json,os,re,sys,time
parser=argparse.ArgumentParser()
parser.add_argument("--frame-repetitions",type=int,choices=(0,3,9,12),default=0)
args=parser.parse_args()
from pathlib import Path
root=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(root))
import review_ui as u
assert u.adb('shell','getprop','ro.kernel.qemu').strip()==b'1'
assert b'feature:android.hardware.type.watch' in u.adb('shell','pm','list','features')
assert b'RunService' not in u.adb('shell','dumpsys','activity','services','dev.wilson.pacewatch')
u.OUT=root/('build/verification/optimized-release-frames' if args.frame_repetitions else 'build/verification/optimized-release-ui')/str(time.time_ns());u.OUT.mkdir(parents=True,exist_ok=True)
print(u.OUT,flush=True)
apk=root/'app/build/outputs/apk/release/app-release.apk'
assert b'Success' in u.adb('install','-r','-g',str(apk))
original=u.adb('shell','settings','get','system','screen_off_timeout').decode().strip()
report={'passed':False,'appSha256':hashlib.sha256(apk.read_bytes()).hexdigest(),'scope':'Normal release UI and native emulator Health Services, synthetic free run. No instrumentation runner, real sensors or account upload.'}
def wait_for(label,seconds=60):
    deadline=time.monotonic()+seconds
    while time.monotonic()<deadline:
        labels=u.texts()
        if label in labels:return labels
        time.sleep(1)
    raise AssertionError((label,labels))
try:
    u.adb('shell','settings','put','system','screen_off_timeout','600000')
    u.adb('shell','input','keyevent','224')
    u.adb('shell','am','start','-n','dev.wilson.pacewatch/.MainActivity')
    wait_for('Start run')
    assert 'Free run' in u.texts(), 'Select the synthetic Free run fixture before this probe'
    u.tap('Start run')
    if 'Start this run?' in u.texts():u.tap('Start')
    wait_for('Pause')
    u.shot('native-running')
    print('Native optimized recording started',flush=True)
    time.sleep(12)
    if args.frame_repetitions:
        from optimized_frame_workload import measure
        report['frameWorkload']=measure(u,args.frame_repetitions)
    report['runningLabels']=u.texts()
    u.shot('native-metrics')
    u.tap('Pause')
    wait_for('PAUSED')
    u.shot('native-paused')
    u.reveal('Finish & save');u.tap('Finish & save')
    u.tap('Save')
    report['summaryLabels']=wait_for('SAVED ON WATCH')
    u.shot('native-saved')
    assert any(re.match(r'Now \d+:\d+', text) for text in report['runningLabels'])
    assert any(float(m[1])>0 for text in report['summaryLabels'] if (m:=re.fullmatch(r'(\d+(?:\.\d+)?) (?:mi|km)', text)))
    assert b'RunService' not in u.adb('shell','dumpsys','activity','services','dev.wilson.pacewatch')
    u.adb('shell','am','force-stop','dev.wilson.pacewatch')
    u.adb('shell','am','start','-n','dev.wilson.pacewatch/.MainActivity')
    wait_for('Start run')
    u.reveal('Saved runs');u.tap('Saved runs')
    entry=next(t for t in u.texts() if '\nPace Watch run' in t)
    u.tap(entry)
    labels=wait_for('SAVED ON WATCH')
    assert all(t in labels for t in report['summaryLabels'][:4]),labels
    u.shot('native-reopened')
    report.update(reopenedAfterProcessRestart=True,historyEntry=entry,reopenedLabels=labels)
    report['passed']=report.get('frameWorkload',{}).get('passed',True)
    print('Native optimized recording saved',flush=True)
finally:
    u.adb('shell','settings','put','system','screen_off_timeout',original)
    (u.OUT/'recording-result.json').write_text(json.dumps(report,indent=2)+'\n')

if not report['passed']:raise SystemExit('Frame acceptance failed; recording saved and report retained')
