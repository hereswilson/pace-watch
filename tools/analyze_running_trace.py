"""Analyze exact gfxinfo workload windows in an existing local Perfetto trace."""
import argparse
import csv
import hashlib
import io
import json
from pathlib import Path
import re
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument('--processor', required=True)
parser.add_argument('--trace', required=True, type=Path)
parser.add_argument('--frames', required=True, type=Path)
parser.add_argument('--output', required=True, type=Path)
args = parser.parse_args()

def query(sql):
    result = subprocess.run([args.processor, 'query', str(args.trace), sql],
                            capture_output=True, text=True, encoding='utf-8', check=True)
    return list(csv.DictReader(io.StringIO(result.stdout)))

reports = []
for workload, prefix in [('settings', 'control'), ('running', 'run')]:
    for repetition in range(1, 4):
        raw = (args.frames/f'{prefix}-{repetition}.txt').read_text(encoding='utf-8')
        pid = int(re.search(r'Graphics info for pid (\d+) \[dev\.wilson\.pacewatch\]', raw).group(1))
        begin = int(re.search(r'Stats since: (\d+)ns', raw).group(1))
        end = int(re.search(r'Uptime: (\d+)', raw).group(1))*1000000
        assert end > begin, 'Invalid graphics measurement window'
        where = f"p.pid={pid} AND f.ts >= {begin} AND f.ts < {end}"
        frames = query(f'''SELECT f.jank_type, f.present_type, count(*) frames,
            round(avg(f.dur)/1e6,3) meanMs FROM actual_frame_timeline_slice f
            JOIN process p USING(upid) WHERE {where} GROUP BY 1,2''')
        assert frames, 'Trace does not contain the measured workload'
        slices = query(f'''SELECT s.name, count(*) samples, round(avg(s.dur)/1e6,3) meanMs,
            round(max(s.dur)/1e6,3) maxMs FROM slice s
            JOIN thread_track t ON s.track_id=t.id JOIN thread th USING(utid)
            JOIN process p USING(upid) WHERE p.pid={pid}
            AND s.ts >= {begin} AND s.ts < {end} AND s.dur>0
            AND s.name IN ('waitForBufferRelease','dequeueBuffer','Recomposer:recompose',
                           'Recomposer:animation','Record View#draw()') GROUP BY 1''')
        reports.append(dict(workload=workload,repetition=repetition,pid=pid,startNs=begin,endNs=end,
                            frames=frames,slices=slices))
report = dict(traceSha256=hashlib.sha256(args.trace.read_bytes()).hexdigest(),
              traceErrors=query("SELECT name,value FROM stats WHERE severity='error' AND value>0"),
              windows=reports)
args.output.write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')
print(args.output)
