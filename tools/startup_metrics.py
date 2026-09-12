"""Parse only fresh MainActivity timing events; no device access."""
import re
import statistics

MARKER = 'Fully drawn dev.wilson.pacewatch/.MainActivity: +'

def fully_drawn(lines, baseline):
    fresh = [line for line in lines if line not in baseline and MARKER in line]
    if not fresh:
        return None
    if len(fresh) != 1:
        raise ValueError('Ambiguous fully-drawn events')
    value = fresh[0].split(MARKER, 1)[1].strip()
    match = re.fullmatch(r'(?:(\d+)m)?(?:(\d+)s)?(?:(\d+)ms)?', value)
    if not match or not any(match.groups()):
        raise ValueError('Malformed fully-drawn duration')
    minutes, seconds, millis = (int(v or 0) for v in match.groups())
    return fresh[0], minutes * 60000 + seconds * 1000 + millis

def summarize(values):
    if len(values) != 10 or any(v < 0 for v in values):
        raise ValueError('Exactly ten nonnegative startup durations required')
    ordered = sorted(values)
    return {'median': statistics.median(ordered), 'p90': ordered[8], 'maximum': ordered[-1]}