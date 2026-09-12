"""Synthetic native text-layout acceptance on an explicit phone emulator; restores font scale."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import time

parser = argparse.ArgumentParser()
parser.add_argument("--serial", required=True)
args = parser.parse_args()
root = Path(__file__).resolve().parents[1]
adb = os.environ.get("ADB") or shutil.which("adb")
if not adb:
    raise SystemExit("Set ADB or put adb on PATH")

def call(*words, binary=False):
    return subprocess.check_output([adb, "-s", args.serial, *words], text=not binary,
                                   encoding=None if binary else "utf-8", timeout=180)

if not re.fullmatch(r"emulator-[0-9]+", args.serial) or call("shell", "getprop", "ro.kernel.qemu").strip() != "1":
    raise SystemExit("Emulator only")
if "feature:android.hardware.type.watch" in call("shell", "pm", "list", "features"):
    raise SystemExit("Phone emulator required")
out = root / "build/verification/text-visibility" / str(time.time_ns())
out.mkdir(parents=True)
report = {"passed": False, "serial": args.serial, "syntheticOnly": True, "cases": [], "installedSha256": {}}
for relative in ["phone/build/outputs/apk/debug/phone-debug.apk", "phone/build/outputs/apk/androidTest/debug/phone-debug-androidTest.apk"]:
    apk = root / relative
    assert "Success" in call("install", "-r", "-g", str(apk))
    package = "dev.wilson.pacewatch" + (".test" if "androidTest" in relative else "")
    remote = call("shell", "pm", "path", package).strip().removeprefix("package:")
    expected = hashlib.sha256(apk.read_bytes()).hexdigest()
    assert call("shell", "sha256sum", remote).split()[0] == expected
    report["installedSha256"][package] = expected
original = call("shell", "settings", "get", "system", "font_scale").strip()
try:
    for scale in ["2.0", "1.0", "1.3"]:
        call("shell", "settings", "put", "system", "font_scale", scale)
        time.sleep(1)
        # Remove only these known synthetic outputs so stale captures cannot count.
        for name in ["linked", "replacement-error"]:
            call("shell", "run-as", "dev.wilson.pacewatch", "rm", "-f", f"files/text-visibility/{name}-{scale}.png")
        result = call("shell", "am", "instrument", "-w", "-e", "expectedFontScale", scale,
                      "-e", "class", "dev.wilson.pacewatch.phone.PhoneAccountUiTest,dev.wilson.pacewatch.phone.TextVisibilityTest",
                      "dev.wilson.pacewatch.test/androidx.test.runner.AndroidJUnitRunner")
        (out / f"instrumentation-{scale}.txt").write_text(result, encoding="utf-8")
        passed = "OK (11 tests)" in result
        report["cases"].append({"fontScale": scale, "passed": passed, "expectedTests": 11})
        for name in ["linked", "replacement-error"]:
            try:
                data = call("exec-out", "run-as", "dev.wilson.pacewatch", "cat", f"files/text-visibility/{name}-{scale}.png", binary=True)
                (out / f"{name}-{scale}.png").write_bytes(data)
            except subprocess.CalledProcessError:
                passed = False
                report["cases"][-1]["passed"] = False
        print(f"Text scale {scale}: {'passed' if passed else 'failed'}", flush=True)
    report["passed"] = all(case["passed"] for case in report["cases"])
finally:
    if original == "null": call("shell", "settings", "delete", "system", "font_scale")
    else: call("shell", "settings", "put", "system", "font_scale", original)
    report["fontScaleRestored"] = call("shell", "settings", "get", "system", "font_scale").strip() == original
    report["passed"] = report["passed"] and report["fontScaleRestored"]
    (out / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(out, flush=True)
raise SystemExit(0 if report["passed"] else 1)
