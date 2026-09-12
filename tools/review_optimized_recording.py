"""Drive the installed optimized release through native emulator recording and save."""
import argparse,hashlib,json,os,re,sys,time
parser=argparse.ArgumentParser()
parser.add_argument("--frame-repetitions",type=int,choices=(0,3,9,12),default=0)
parser.add_argument("--memory",action="store_true",help="Collect diagnostic process memory checkpoints; not a peak-memory acceptance gate")
args=parser.parse_args()
if args.memory and args.frame_repetitions:
    parser.error("Memory inspection perturbs timing; run it separately from frame acceptance")
from pathlib import Path
root=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(root))
import review_ui as u
assert u.adb('shell','getprop','ro.kernel.qemu').strip()==b'1'
assert b'feature:android.hardware.type.watch' in u.adb('shell','pm','list','features')
assert b'RunService' not in u.adb('shell','dumpsys','activity','services','dev.wilson.pacewatch')
u.OUT=root/('build/verification/optimized-release-frames' if args.frame_repetitions else 'build/verification/optimized-release-memory' if args.memory else 'build/verification/optimized-release-ui')/str(time.time_ns());u.OUT.mkdir(parents=True,exist_ok=True)
print(u.OUT,flush=True)
apk=root/'app/build/outputs/apk/release/app-release.apk'
assert b'Success' in u.adb('install','-r','-g',str(apk))
original=u.adb('shell','settings','get','system','screen_off_timeout').decode().strip()
report={'passed':False,'appSha256':hashlib.sha256(apk.read_bytes()).hexdigest(),'scope':'Normal release UI and native emulator Health Services, synthetic free run. No instrumentation runner, real sensors or account upload.'}
def memory_checkpoint(label,expected_pid=None):
    if not args.memory:return None
    package='dev.wilson.pacewatch'
    pid=u.adb('shell','pidof',package).decode().strip()
    assert re.fullmatch(r'[1-9][0-9]*',pid), 'Expected one live app process'
    if expected_pid is not None:assert pid==expected_pid, 'App process changed during memory workload'
    status=u.adb('shell','cat',f'/proc/{pid}/status').decode()
    meminfo=u.adb('shell','dumpsys','meminfo',pid).decode()
    assert u.adb('shell','pidof',package).decode().strip()==pid, 'App process changed during checkpoint'
    (u.OUT/f'{label}-status.txt').write_text(status,encoding='utf-8',newline='\n')
    (u.OUT/f'{label}-meminfo.txt').write_text(meminfo,encoding='utf-8',newline='\n')
    counters={}
    for field in ('VmHWM','VmRSS'):
        match=re.search(rf'^{field}:\s+(\d+) kB\r?$',status,re.M)
        assert match and int(match[1])>0, f'Missing or invalid {field}'
        counters[field+'KiB']=int(match[1])
    for field in ('PSS','RSS'):
        match=re.search(rf'TOTAL {field}:\s+(\d+)',meminfo)
        assert match and int(match[1])>0, f'Missing or invalid TOTAL {field}'
        counters['dumpsys'+field+'KiB']=int(match[1])
    report.setdefault('memoryCheckpoints',[]).append(dict(label=label,pid=pid,**counters))
    return pid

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
    if args.memory:
        u.adb('shell','am','force-stop','dev.wilson.pacewatch')
        report['memoryScope']='Diagnostic baseline only; approximate kernel RSS high-water and checkpoint PSS/RSS, not exact peak PSS or leak acceptance. Short synthetic run, existing small history; excludes six-hour replay/export and large-history/route UI.'
        report['deviceFingerprint']=u.adb('shell','getprop','ro.build.fingerprint').decode().strip()
        report['memoryAcceptancePassed']=None
    u.adb('shell','am','start','-n','dev.wilson.pacewatch/.MainActivity')
    wait_for('Start run')
    assert 'Free run' in u.texts(), 'Select the synthetic Free run fixture before this probe'
    recording_pid=memory_checkpoint('ready')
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
    memory_checkpoint('running',recording_pid)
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
    memory_checkpoint('saved',recording_pid)
    u.adb('shell','am','force-stop','dev.wilson.pacewatch')
    u.adb('shell','am','start','-n','dev.wilson.pacewatch/.MainActivity')
    wait_for('Start run')
    u.reveal('Saved runs');u.tap('Saved runs')
    entry=next(t for t in u.texts() if '\nPace Watch run' in t)
    u.tap(entry)
    labels=wait_for('SAVED ON WATCH')
    assert all(t in labels for t in report['summaryLabels'][:4]),labels
    u.shot('native-reopened')
    reopened_pid=memory_checkpoint('reopened')
    if args.memory:assert reopened_pid!=recording_pid, 'Expected a fresh app process after force-stop'
    report.update(reopenedAfterProcessRestart=True,historyEntry=entry,reopenedLabels=labels)
    report['passed']=report.get('frameWorkload',{}).get('passed',True)
    print('Native optimized recording saved',flush=True)
finally:
    if original=='null':u.adb('shell','settings','delete','system','screen_off_timeout')
    else:u.adb('shell','settings','put','system','screen_off_timeout',original)
    (u.OUT/'recording-result.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')

if not report['passed']:raise SystemExit('Frame acceptance failed; recording saved and report retained')
