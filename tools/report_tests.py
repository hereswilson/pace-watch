"""Summarize fresh Gradle JVM XML and coverage; no inferred physical-device coverage."""
from pathlib import Path
import json, xml.etree.ElementTree as ET
root = Path(__file__).resolve().parents[1]
report = {"jvm": {}, "scope": "JVM execution only; Android integration and device results recorded separately"}
for module, task in [("core", "test"), ("backup", "test"), ("app", "testDebugUnitTest"), ("phone", "testDebugUnitTest")]:
    paths = list((root/module/"build/test-results"/task).glob("TEST-*.xml"))
    if not paths: raise SystemExit("Missing results: " + module)
    suites = [ET.parse(path).getroot() for path in paths]
    report["jvm"][module] = {k: sum(int(s.get(k, "0")) for s in suites) for k in ["tests", "failures", "errors", "skipped"]}
coverage = root/"build/reports/jacoco/coverageReport/coverageReport.xml"
if not coverage.exists(): raise SystemExit("Missing coverage XML; run full verify")
if coverage.exists():
    xml = ET.parse(coverage).getroot()
    report["coverage"] = {c.get("type"): {"covered": int(c.get("covered")), "missed": int(c.get("missed"))} for c in xml.findall("counter")}
    report["criticalClassCoverage"] = {}
    for c in xml.findall("package/class"):
        if c.get("name").rsplit("/", 1)[-1] in {"CurrentPace", "DistanceLaps", "RouteReducer", "RunSession", "RecordingFiles", "RunUploadContract", "RunViewModel"}:
            report["criticalClassCoverage"][c.get("name")] = {r.get("type"): {"covered": int(r.get("covered")), "missed": int(r.get("missed"))} for r in c.findall("counter") if r.get("type") in {"BRANCH", "LINE"}}
if "criticalClassCoverage" in report:
    expected={"CurrentPace", "DistanceLaps", "RouteReducer", "RunSession", "RecordingFiles", "RunUploadContract", "RunViewModel"}
    actual={name.rsplit("/",1)[-1] for name in report["criticalClassCoverage"]}
    if expected-actual: raise SystemExit("Missing critical coverage classes: "+str(sorted(expected-actual)))
    for name, counters in report["criticalClassCoverage"].items():
        if counters.get("LINE", {}).get("covered", 0) == 0:
            raise SystemExit("Expected exercised class missing from coverage: " + name)
output = root/"build/verification/tests.json"
output.parent.mkdir(parents=True, exist_ok=True)
output.write_text(json.dumps(report, indent=2))
print(json.dumps(report, indent=2))
if any(row["failures"] or row["errors"] for row in report["jvm"].values()): raise SystemExit(1)
