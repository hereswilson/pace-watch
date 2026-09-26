"""Opt-in UI acceptance in a separate test host against the optimized app; emulator only.
Build with -PreleaseAcceptance -PlocalReleaseProbe as documented in RELEASE-TESTING.md.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import time

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--serial", required=True)
args = parser.parse_args()
adb = os.environ.get("ADB") or shutil.which("adb")
if not adb:
    raise SystemExit("Set ADB or put adb on PATH")

def call(*words, binary=False, check=True):
    return subprocess.run([adb, "-s", args.serial, *words], check=check, capture_output=True,
                          text=not binary, encoding=None if binary else "utf-8", timeout=300)

if not re.fullmatch(r"emulator-[0-9]+", args.serial) or call("shell", "getprop", "ro.kernel.qemu").stdout.strip() != "1":
    raise SystemExit("Emulator only")
if "feature:android.hardware.type.watch" not in call("shell", "pm", "list", "features").stdout:
    raise SystemExit("Wear emulator required")
app = "dev.wilson.pacewatch"
host = app + ".releaseprobe"
if "RunService" in call("shell", "dumpsys", "activity", "services", app).stdout:
    raise SystemExit("Existing recording must be finished before acceptance")
artifacts = {
    app: root / "app/build/outputs/apk/release/app-release.apk",
    host: root / "release-probe/build/outputs/apk/debug/release-probe-debug.apk",
    host + ".test": root / "release-probe/build/outputs/apk/androidTest/debug/release-probe-debug-androidTest.apk",
}
mapping = root / "app/build/outputs/mapping/release/mapping.txt"
renamed = [line for line in mapping.read_text(encoding="utf-8").splitlines()
           if line.startswith("dev.wilson.pacewatch.") and " -> " in line
           and line.split(" -> ")[0] != line.split(" -> ")[1].rstrip(":")]
if not renamed:
    raise SystemExit("No optimized production mapping found")
out = root / "build/verification/release-instrumentation" / str(time.time_ns())
out.mkdir(parents=True)
report = {"passed": False, "renamedProductionTypes": len(renamed), "installedSha256": {}}
for package, path in artifacts.items():
    expected = hashlib.sha256(path.read_bytes()).hexdigest()
    result = call("install", "-r", "-g", str(path))
    if "Success" not in result.stdout:
        raise SystemExit(result.stdout + result.stderr)
    remote = call("shell", "pm", "path", package).stdout.strip().removeprefix("package:")
    actual = call("shell", "sha256sum", remote).stdout.split()[0]
    if actual != expected:
        raise SystemExit("Installed artifact mismatch: " + package)
    report["installedSha256"][package] = actual
# Only remove the host's known previous test outputs, never target-app data.
for name in ["result.json", "running.png", "saved.png", "reopened.png"]:
    call("shell", "run-as", host, "rm", "-f", "files/release-acceptance/" + name)
result = call("shell", "am", "instrument", "-w", "-e", "class",
              host + ".ReleaseFlowTest#optimizedRunSavesAndReopensAfterProcessRestart", host + ".test/androidx.test.runner.AndroidJUnitRunner")
(out / "instrumentation.txt").write_text(result.stdout + result.stderr, encoding="utf-8")
for name in ["result.json", "running.png", "saved.png", "reopened.png"]:
    fetched = call("exec-out", "run-as", host, "cat", "files/release-acceptance/" + name,
                   binary=True, check=False)
    valid_png = not name.endswith(".png") or fetched.stdout.startswith(b"\x89PNG\r\n\x1a\n")
    if fetched.returncode == 0 and valid_png:
        (out / name).write_bytes(fetched.stdout)
    else:
        report.setdefault("fetchErrors", []).append(name)
        (out / (name + ".fetch-error.txt")).write_bytes(fetched.stdout + fetched.stderr)
if (out / "result.json").exists():
    report["journey"] = json.loads((out / "result.json").read_text(encoding="utf-8"))
report["passed"] = ("OK (1 test)" in result.stdout and report.get("journey", {}).get("passed") is True
                    and not report.get("fetchErrors"))
report["mappingSha256"] = hashlib.sha256(mapping.read_bytes()).hexdigest()
report["servicesAfter"] = call("shell", "dumpsys", "activity", "services", app).stdout
(out / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
print(out)
print("Release acceptance passed" if report["passed"] else "Release acceptance failed")
raise SystemExit(0 if report["passed"] else 1)
