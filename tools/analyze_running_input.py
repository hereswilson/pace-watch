"""Inspect actual app-channel input cadence in retained graphics diagnostic traces."""
import csv, hashlib, io, json, re, statistics, subprocess
from pathlib import Path

root=Path(__file__).resolve().parents[1]
processor=root/'build/verification/trace-tools/trace_processor_shell.exe'

def percentile(values, p):
    return sorted(values)[max(0, int(len(values)*p+.999999)-1)] if values else None

reports={}
for mode in ('detail','no-gfx'):
    trace=root/f'build/verification/trace-tools/continuous-{mode}.perfetto-trace'
    frames=root/f'build/verification/continuous-{mode}-frames'
    sql="""SELECT ts,name FROM slice WHERE name LIKE 'publishMotionEvent(inputChannel=%dev.wilson.pacewatch/dev.wilson.pacewatch.MainActivity, action=%)' ORDER BY ts"""
    result=subprocess.run([str(processor),'query',str(trace),sql],capture_output=True,encoding='utf-8',check=True)
    events=[(int(r['ts']),re.search(r'action=(\w+)\)',r['name'])[1]) for r in csv.DictReader(io.StringIO(result.stdout))]
    assert events, 'Missing app input events'
    windows=[]
    for prefix,count in (('control',3),('run',9)):
        for number in range(1,count+1):
            raw=(frames/f'{prefix}-{number}.txt').read_text(encoding='utf-8')
            begin=int(re.search(r'Stats since: (\d+)ns',raw)[1])
            end=int(re.search(r'Uptime: (\d+)',raw)[1])*1000000
            selected=[(t,a) for t,a in events if begin<=t<end]
            downs=sum(a=='DOWN' for _,a in selected)
            ups=sum(a=='UP' for _,a in selected)
            assert downs==ups==20, (mode,prefix,number,downs,ups)
            gestures=[]; current=None
            for t,a in selected:
                if a=='DOWN':
                    assert current is None
                    current={'start':t,'moves':[]}
                elif a=='MOVE':
                    assert current is not None
                    current['moves'].append(t)
                elif a=='UP':
                    assert current is not None
                    current['end']=t;gestures.append(current);current=None
                else: raise AssertionError(a)
            assert current is None
            intervals=[(b-a)/1e6 for g in gestures for a,b in zip(g['moves'],g['moves'][1:])]
            windows.append({'workload':prefix,'repetition':number,'jankPercent':float(re.search(r'^Janky frames:.*?\(([\d.]+)%\)',raw,re.M)[1]),'gestures':len(gestures),'moves':sum(len(g['moves']) for g in gestures),'medianMovesPerGesture':statistics.median(len(g['moves']) for g in gestures),'medianGestureMs':round(statistics.median((g['end']-g['start'])/1e6 for g in gestures),3),'medianMoveIntervalMs':round(statistics.median(intervals),3),'p95MoveIntervalMs':round(percentile(intervals,.95),3),'minimumMoveIntervalMs':round(min(intervals),3)})
    counter_sql = "SELECT t.name,c.value,count(*) samples FROM counter c JOIN counter_track t ON c.track_id=t.id WHERE t.name IN ('RenderRate','RefreshRateChangePending','VsyncWorkDuration-app','VsyncWorkDuration-sf') GROUP BY t.name,c.value ORDER BY t.name,c.value"
    counters=subprocess.run([str(processor),'query',str(trace),counter_sql],capture_output=True,encoding='utf-8',check=True)
    rate_counters=list(csv.DictReader(io.StringIO(counters.stdout)))
    reports[mode]={'rateCounters':rate_counters,'traceSha256':hashlib.sha256(trace.read_bytes()).hexdigest(),'appChannelEvents':len(events),'windows':windows}
report={'scope':'Actual app-channel publishMotionEvent events in two previously captured traces, matched to exact raw gfxinfo windows. Event publication cadence is not hardware touch frequency, app consumption latency or proof of causality. No new benchmark or production change.','traces':reports}
out=root/'verification/running-input-cadence.json'
out.write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')
print(json.dumps(report,indent=2))
