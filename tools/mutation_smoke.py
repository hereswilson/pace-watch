"""Deliberate faults; require assertion failures, restore each source byte-for-byte.
Run only when no other build/editor is changing these files. Full verify must follow.
"""
from pathlib import Path
import argparse
import hashlib, json, os, subprocess, time, xml.etree.ElementTree as ET
root = Path(__file__).resolve().parents[1]
out = root/"build/mutations"
out.mkdir(parents=True, exist_ok=True)
wrapper = str(root/("gradlew.bat" if os.name == "nt" else "gradlew"))
cases = [
    ("stale-pace", "core/src/main/kotlin/dev/wilson/pacewatch/domain/CurrentPace.kt", "now - time in 0..5000", "now - time in 0..6000", ":core:test", "CurrentPaceTest", "invalidReadingsFreshnessBoundaryAndLongGapsAreExplicit"),
    ("missed-lap-boundary", "core/src/main/kotlin/dev/wilson/pacewatch/domain/DistanceLaps.kt", "while (distance >= (records.size + 1) * interval)", "while (distance > (records.size + 1) * interval)", ":app:testDebugUnitTest", "DistanceLapsTest", "oneThousandMileBoundariesDoNotLoseFloatingPointCrossings"),
    ("publish-unfinished-save", "app/src/main/java/dev/wilson/pacewatch/data/RecordingFiles.kt", "check(value.ended)", "check(true)", ":app:testDebugUnitTest", "RecordingFilesTest", "unfinishedSaveIsRejectedWithoutPublishingARecording"),
    ("wide-route-gap", "core/src/main/kotlin/dev/wilson/pacewatch/domain/RunSession.kt", "after.key - before.key > ROUTE_METRIC_WINDOW_MS", "after.key - before.key > Long.MAX_VALUE", ":app:testDebugUnitTest", "RunSessionTest", "routeInterpolationHasAnInclusiveFifteenSecondWindowAndDoesNotBlockFreshFixes"),
]
parser = argparse.ArgumentParser()
parser.add_argument('--case', choices=[case[0] for case in cases])
selected = parser.parse_args().case
if selected:
    cases = [case for case in cases if case[0] == selected]
results = []
for name, relative, old, new, task, test, expected in cases:
    file = root/relative
    original = file.read_bytes()
    text = original.decode("utf-8")
    if text.count(old) != 1: raise SystemExit("Mutation anchor changed: " + name)
    backup = out/(name + ".original")
    backup.write_bytes(original)
    module, task_name = task.strip(":").split(":")
    report = root/module/"build/test-results"/task_name/("TEST-dev.wilson.pacewatch."+test+".xml")
    if report.exists(): report.unlink()
    try:
        file.write_text(text.replace(old, new, 1), encoding="utf-8")
        with (out/(name+".log")).open("w", encoding="utf-8") as log:
            process = subprocess.run([wrapper, "--no-daemon", "-Pkotlin.compiler.execution.strategy=in-process", "--console=plain", task, "--tests", "dev.wilson.pacewatch."+test], cwd=root, stdout=log, stderr=subprocess.STDOUT)
        failures = []
        if report.exists():
            failures = [case.get("name") for case in ET.parse(report).getroot().findall("testcase") if case.find("failure") is not None]
        killed = process.returncode != 0 and any(expected in f for f in failures)
        results.append({"fault": name, "caughtByAssertions": killed, "failingTests": failures})
        print(name + ": " + ("caught" if killed else "NOT VERIFIED"), flush=True)
        if not killed: raise RuntimeError("Fault survived or build failed before expected assertion: " + name)
    finally:
        file.write_bytes(original)
        assert hashlib.sha256(file.read_bytes()).digest() == hashlib.sha256(original).digest()
        (out/"results.json").write_text(json.dumps(results, indent=2))
print("All selected faults caught; original source restored. Run full verify next.", flush=True)
