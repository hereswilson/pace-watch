"""Replace an installed baseline APK without clearing data, then verify the fixture.

Uses the candidate instrumentation APK on both versions. Production storage methods
execute in the installed target application. Only emulator serials are accepted.
"""
import argparse
import hashlib
import json
import os
import re
from pathlib import Path
import subprocess
import uuid

parser = argparse.ArgumentParser()
parser.add_argument("--serial", required=True)
parser.add_argument("--module", choices=["app", "phone"], required=True)
parser.add_argument("--baseline-apk", required=True, type=Path)
parser.add_argument("--candidate-apk", required=True, type=Path)
parser.add_argument("--test-apk", required=True, type=Path)
parser.add_argument("--report", required=True, type=Path)
args = parser.parse_args()
adb = os.environ["ADB"]


def call(*words):
    return subprocess.check_output([adb, "-s", args.serial, *map(str, words)], text=True, timeout=180)


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


assert args.serial.startswith("emulator-")
assert call("shell", "getprop", "ro.kernel.qemu").strip() == "1", "Emulator required"
watch = "feature:android.hardware.type.watch" in call("shell", "pm", "list", "features")
assert watch == (args.module == "app"), "Incorrect emulator form factor"
assert digest(args.baseline_apk) != digest(args.candidate_apk), "Must replace a different build"
token = str(uuid.uuid4())
report = {"token": token, "serial": args.serial, "passed": False,
          "baselineSha256": digest(args.baseline_apk), "candidateSha256": digest(args.candidate_apk),
          "testSha256": digest(args.test_apk), "phases": [],
          "module": args.module,
          "limits": ["Emulator only", "Same schema app replacement",
                     "Not an OS installer power-loss test or a schema-version migration",
                     "Synthetic account and unscheduled upload; no live Runna verification"]}


def installed_digest():
    location = call("shell", "pm", "path", "dev.wilson.pacewatch").strip()
    assert location.startswith("package:") and "\n" not in location
    pulled = args.report.parent / "installed-probe.apk"
    try:
        call("pull", location.removeprefix("package:"), pulled)
        return digest(pulled)
    finally:
        pulled.unlink(missing_ok=True)


def phase(value):
    test_class = "dev.wilson.pacewatch.WatchUpgradeProbe" if watch else "dev.wilson.pacewatch.phone.PhoneUpgradeProbe"
    result = call("shell", "am", "instrument", "-w", "-e", "class",
                  test_class, "-e", "upgradePhase", value,
                  "-e", "upgradeToken", token,
                  "dev.wilson.pacewatch.test/androidx.test.runner.AndroidJUnitRunner")
    assert "OK (1 test)" in result, result
    report["phases"].append(value)
    print(value + " passed", flush=True)


def version():
    return int(re.search(r"versionCode=(\d+)", call("shell", "dumpsys", "package", "dev.wilson.pacewatch")).group(1))


args.report.parent.mkdir(parents=True, exist_ok=True)
try:
    assert "Success" in call("install", "-r", args.baseline_apk)
    assert installed_digest() == report["baselineSha256"]
    report["baselineVersion"] = version()
    assert "Success" in call("install", "-r", args.test_apk)
    phase("prepare")
    call("shell", "am", "force-stop", "dev.wilson.pacewatch")
    assert "Success" in call("install", "-r", args.candidate_apk)
    assert installed_digest() == report["candidateSha256"]
    report["candidateVersion"] = version()
    assert report["candidateVersion"] > report["baselineVersion"], "Must upgrade versionCode"
    phase("verify")
    report["passed"] = True
finally:
    args.report.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
print("Install-over upgrade passed; no uninstall or data clear", flush=True)
