"""Compare retained framestats samples; these are not all frames in the gfxinfo summary."""
import csv
import json
import math
from pathlib import Path
import statistics

root = Path(__file__).resolve().parents[1]
reports = []
for workload, folder, prefix in [('running', 'running-frames', 'run'), ('settings', 'frames', 'run'),
                                 ('instrumented-settings', 'running-frames', 'control')]:
    for repetition in range(1, 4):
        path = root/f'build/verification/{folder}/{prefix}-{repetition}.txt'
        lines = path.read_text(encoding='utf-8').splitlines()
        start = next(i for i, line in enumerate(lines) if line.startswith('Flags,'))
        rows = []
        for row in csv.DictReader(lines[start:]):
            try:
                values = {key: int(value) for key, value in row.items() if key and value is not None}
                if values.get('Flags') == 0 and values.get('FrameCompleted', 0) > values['IntendedVsync']:
                    rows.append(values)
            except (ValueError, KeyError):
                break
        if not rows: raise SystemExit('No complete samples: '+str(path))
        pairs = {'deadlineMs': ('FrameDeadline','IntendedVsync'),
                 'cpuSubmissionMs': ('CommandSubmissionCompleted','IntendedVsync'),
                 'afterSubmissionToGpuCompleteMs': ('GpuCompleted','CommandSubmissionCompleted'),
                 'totalMs': ('FrameCompleted','IntendedVsync')}
        report = {'workload': workload, 'repetition': repetition, 'retainedSamples': len(rows)}
        for label, (end, begin) in pairs.items():
            values = sorted((row[end]-row[begin])/1e6 for row in rows)
            report[label] = {'median':statistics.median(values), 'p95':values[math.ceil(.95*len(values))-1]}
        reports.append(report)
out = root/'build/verification/running-frames/breakdown.json'
out.write_text(json.dumps(reports,indent=2)+'\n',encoding='utf-8')
print(json.dumps(reports,indent=2))
