"""Match retained gfxinfo samples to native FrameTimeline by process and vsync token."""
import argparse, collections, csv, hashlib, io, json, re, statistics, subprocess
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument('--processor', required=True)
parser.add_argument('--trace', required=True, type=Path)
parser.add_argument('--frames', required=True, type=Path)
parser.add_argument('--prefix', choices=['frames', 'run'], default='frames')
parser.add_argument('--repetitions', required=True, type=int, choices=range(3,13))
parser.add_argument('--output', required=True, type=Path)
args = parser.parse_args()
args.output.mkdir(parents=True, exist_ok=True)
samples=[]
for window in range(1,args.repetitions+1):
    raw=(args.frames/f'{args.prefix}-{window}.txt').read_text(encoding='utf-8')
    pid=int(re.search(r'Graphics info for pid (\d+)',raw)[1])
    block=raw.split('---PROFILEDATA---')[1].strip()
    for row in csv.DictReader(io.StringIO(block)):
        values={k:int(v) for k,v in row.items() if k and v}
        if values['Flags'] != 0 or values['FrameCompleted'] <= values['IntendedVsync']: continue
        token=values['FrameTimelineVsyncId']
        assert token>0, 'Missing frame token'
        samples.append((window,pid,token,values['IntendedVsync'],values['FrameDeadline'],values['GpuCompleted'],values['CommandSubmissionCompleted']))
assert len({(r[0],r[2]) for r in samples})==len(samples), 'Ambiguous retained frame tokens'
values=','.join('('+','.join(map(str,row))+')' for row in samples)
sql=f"""WITH samples(window,pid,token,intended,deadline,gpu,submission) AS (VALUES {values})
SELECT s.*, COALESCE(f.id,-1) actualId, COALESCE(e.id,-1) expectedId,
 f.jank_type, f.present_type, f.on_time_finish,
 f.ts+f.dur actualEnd, e.ts+e.dur expectedEnd,
 f.ts+f.dur-s.gpu gpuToActualEndNs, e.ts+e.dur-s.deadline deadlineDifferenceNs,
 COALESCE(sf.id,-1) displayId, sf.ts+sf.dur displayEnd
FROM samples s LEFT JOIN process p ON p.pid=s.pid
LEFT JOIN actual_frame_timeline_slice f ON f.upid=p.upid AND f.surface_frame_token=s.token
LEFT JOIN expected_frame_timeline_slice e ON e.upid=p.upid AND e.surface_frame_token=s.token AND e.layer_name=f.layer_name
LEFT JOIN actual_frame_timeline_slice sf ON sf.display_frame_token=f.display_frame_token AND sf.surface_frame_token IS NULL
ORDER BY s.window,s.token"""
(args.output/'join.sql').write_text(sql,encoding='utf-8')
result=subprocess.run([args.processor,'query',str(args.trace)],input=sql,capture_output=True,text=True,encoding='utf-8',check=True)
(args.output/'joined.csv').write_text(result.stdout,encoding='utf-8')
rows=list(csv.DictReader(io.StringIO(result.stdout)))
assert len(rows)==len(samples), 'Join multiplied rows; do not infer one frame per sample'
assert all(int(r['actualId'])>=0 and int(r['expectedId'])>=0 for r in rows), 'Some samples lack a native timeline match'
windows=[]
for window in range(1,args.repetitions+1):
    selected=[r for r in rows if int(r['window'])==window]
    assert selected, 'Missing window'
    def median_delta(end,start): return round(statistics.median((int(r[end])-int(r[start]))/1e6 for r in selected),3)
    displayed=[r for r in selected if int(r['displayId'])>=0]
    windows.append({'displayMatchedSamples':len(displayed),
                    'medianDisplayEndFromIntendedMs':round(statistics.median((int(r['displayEnd'])-int(r['intended']))/1e6 for r in displayed),3) if displayed else None,
                    'medianDisplayEndFromGpuMs':round(statistics.median((int(r['displayEnd'])-int(r['gpu']))/1e6 for r in displayed),3) if displayed else None,
                    'window':window,'matchedSamples':len(selected),
                    'presentTypes':dict(collections.Counter(r['present_type'] for r in selected)),
                    'jankTypes':dict(collections.Counter(r['jank_type'] for r in selected)),
                    'onTimeFinish':dict(collections.Counter(r['on_time_finish'] for r in selected)),
                    'medianRawDeadlineMs':median_delta('deadline','intended'),
                    'medianNativeDeadlineMs':median_delta('expectedEnd','intended'),
                    'medianGpuToNativeEndMs':round(statistics.median(int(r['gpuToActualEndNs'])/1e6 for r in selected),3),
                    'maxAbsDeadlineDifferenceNs':max(abs(int(r['deadlineDifferenceNs'])) for r in selected)})
report={'traceSha256':hashlib.sha256(args.trace.read_bytes()).hexdigest(),'matchedSamples':len(rows),
        'scope':'Exact process/token joins for retained framestats rows, not the complete gfxinfo frame population.', 'windows':windows}
(args.output/'report.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')
print(json.dumps(report,indent=2))
