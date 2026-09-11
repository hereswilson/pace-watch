"""Opt-in process-death tests on an explicitly selected watch emulator; synthetic stores only.
Build/install app and androidTest APKs first with tools/run_android.py.
"""
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import uuid

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--serial", required=True)
args = parser.parse_args()
adb = os.environ.get("ADB") or shutil.which("adb")
if not adb:
    raise SystemExit("Set ADB or put adb on PATH")

def call(*words):
    return subprocess.check_output([adb, "-s", args.serial, *words], text=True, timeout=120)

if call("shell", "getprop", "ro.kernel.qemu").strip() != "1":
    raise SystemExit("Crash probe requires an emulator; physical devices are refused")
if "feature:android.hardware.type.watch" not in call("shell", "pm", "list", "features"):
    raise SystemExit("Select a watch emulator")
out = root / "build/verification/crash"
out.mkdir(parents=True, exist_ok=True)
(out / "results.json").unlink(missing_ok=True)
results = []
for scenario in ["inside-transaction", "after-commit", "sealed-before-export"]:
    token = str(uuid.uuid4())
    for phase in ["crash", "verify"]:
        result = call("shell", "am", "instrument", "-w", "-e", "class",
                      "dev.wilson.pacewatch.CrashRecoveryProbe", "-e", "notAnnotation", "dev.wilson.pacewatch.Diagnostic",
                      "-e", "crashScenario", scenario, "-e", "crashPhase", phase,
                      "-e", "crashToken", token,
                      "dev.wilson.pacewatch.test/androidx.test.runner.AndroidJUnitRunner")
        (out / f"{scenario}-{phase}.txt").write_text(result, encoding="utf-8")
        expected = "Process crashed" if phase == "crash" else "OK (1 test)"
        if expected not in result:
            raise SystemExit(f"{scenario}/{phase}: expected {expected}; inspect {out}")
    results.append({"scenario": scenario, "processKilled": True, "recoveryPassed": True})
    print(scenario + ": killed and recovered", flush=True)
(out / "results.json").write_text(json.dumps(results, indent=2) + "\n", encoding="utf-8")
