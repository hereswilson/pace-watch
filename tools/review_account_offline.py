"""Offline-only synthetic account check on an optimized Wear app; explicit emulator."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import time

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--serial", required=True)
parser.add_argument("--label", choices=("before", "after"), required=True)
args = parser.parse_args()
root = Path(__file__).resolve().parents[1]
adb = os.environ.get("ADB") or shutil.which("adb")
if not adb or not re.fullmatch(r"emulator-[0-9]+", args.serial):
    raise SystemExit("Set ADB and select an explicit emulator")
app = "dev.wilson.pacewatch"
host = app + ".releaseprobe"
out = root / "build/verification/account-offline" / (args.label + "-" + str(time.time_ns()))
out.mkdir(parents=True)

def call(*words, binary=False):
    return subprocess.run([adb, "-s", args.serial, *words], check=True, capture_output=True,
                          text=not binary, encoding=None if binary else "utf-8", timeout=180).stdout

def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def install(path, package):
    assert "Success" in call("install", "-r", "-g", str(path))
    remote = call("shell", "pm", "path", package).strip().removeprefix("package:")
    assert call("shell", "sha256sum", remote).split()[0] == sha(path)
    report.setdefault("artifacts", {})[path.name] = sha(path)

def fixture(phase):
    result = call("shell", "am", "instrument", "-w", "-e", "class", app + ".AccountReleaseProbe",
                  "-e", "accountPhase", phase, app + ".test/androidx.test.runner.AndroidJUnitRunner")
    (out / (phase + ".txt")).write_text(result, encoding="utf-8")
    assert "OK (1 test)" in result, "Fixture failed: " + phase

assert call("shell", "getprop", "ro.kernel.qemu").strip() == "1"
assert "feature:android.hardware.type.watch" in call("shell", "pm", "list", "features")
assert "RunService" not in call("shell", "dumpsys", "activity", "services", app)
network = {key: call("shell", "settings", "get", "global", key).strip()
           for key in ("wifi_on", "mobile_data", "airplane_mode_on")}
assert all(v in ("0", "1") for v in network.values()), network
screen = call("shell", "settings", "get", "system", "screen_off_timeout").strip()
original = out / "original.apk"
remote = call("shell", "pm", "path", app).strip().removeprefix("package:")
call("pull", remote, str(original))
report = {"passed": False, "networkBefore": network, "originalSha256": sha(original),
          "scope": "Optimized UI; debug-only synthetic preparation and subsequent private inspection"}
report["device"] = {"fingerprint": call("shell", "getprop", "ro.build.fingerprint").strip(),
                    "fontScale": call("shell", "settings", "get", "system", "font_scale").strip()}
prepared = False
try:
    call("shell", "am", "force-stop", app)
    call("shell", "cmd", "connectivity", "airplane-mode", "enable")
    call("shell", "svc", "wifi", "disable")
    call("shell", "svc", "data", "disable")
    call("shell", "settings", "put", "system", "screen_off_timeout", "600000")
    # Native host independently requires zero networks before the app is opened.
    (out / "offline-connectivity.txt").write_text(call("shell", "dumpsys", "connectivity"), encoding="utf-8")
    debug = root / "app/build/outputs/apk/debug/app-debug.apk"
    install(debug, app)
    install(root / "app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk", app + ".test")
    fixture("prepare")
    prepared = True
    release = root / "app/build/outputs/apk/release/app-release.apk"
    mapping = root / "app/build/outputs/mapping/release/mapping.txt"
    assert any(line.startswith("dev.wilson.pacewatch.") and " -> " in line
               and line.split(" -> ")[0] != line.split(" -> ")[1].rstrip(":")
               for line in mapping.read_text(encoding="utf-8").splitlines())
    report["mappingSha256"] = sha(mapping)
    install(release, app)
    install(root / "release-probe/build/outputs/apk/debug/release-probe-debug.apk", host)
    install(root / "release-probe/build/outputs/apk/androidTest/debug/release-probe-debug-androidTest.apk", host + ".test")
    for name in ("account-offline.json", "account-offline.png"):
        call("shell", "run-as", host, "rm", "-f", "files/release-acceptance/" + name)
    result = call("shell", "am", "instrument", "-w", "-e", "class",
                  host + ".ReleaseFlowTest#offlineAccountCheckReleasesControlsAndPreservesPresentation",
                  host + ".test/androidx.test.runner.AndroidJUnitRunner")
    (out / "ui.txt").write_text(result, encoding="utf-8")
    report["uiPassed"] = "OK (1 test)" in result
    for name in ("account-offline.json", "account-offline.png"):
        try:
            data = call("exec-out", "run-as", host, "cat", "files/release-acceptance/" + name, binary=True)
            if name.endswith(".png"):
                assert data.startswith(bytes.fromhex("89504e470d0a1a0a"))
            (out / name).write_bytes(data)
        except (subprocess.CalledProcessError, AssertionError):
            report.setdefault("missingArtifacts", []).append(name)
    call("shell", "am", "force-stop", app)
    install(debug, app)
    fixture("preserved")
    report["storagePreserved"] = True
    journey = json.loads((out / "account-offline.json").read_text(encoding="utf-8")) if (out / "account-offline.json").exists() else {}
    report["passed"] = report["uiPassed"] and journey.get("passed") is True and not report.get("missingArtifacts")
finally:
    call("shell", "am", "force-stop", app)
    try:
        if prepared:
            install(root / "app/build/outputs/apk/debug/app-debug.apk", app)
            fixture("cleanup")
            report["fixtureRemoved"] = True
    finally:
        try:
            install(original, app)
            call("shell", "am", "force-stop", app)
            report["originalRestored"] = True
        finally:
            call("shell", "cmd", "connectivity", "airplane-mode", "enable" if network["airplane_mode_on"] == "1" else "disable")
            call("shell", "svc", "wifi", "enable" if network["wifi_on"] == "1" else "disable")
            call("shell", "svc", "data", "enable" if network["mobile_data"] == "1" else "disable")
            call("shell", "settings", "put", "system", "screen_off_timeout", screen)
            report["networkAfter"] = {key: call("shell", "settings", "get", "global", key).strip() for key in network}
            report["networkRestored"] = report["networkAfter"] == network
            report["passed"] = bool(report["passed"] and report["networkRestored"] and report.get("fixtureRemoved") and report.get("originalRestored"))
            (out / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
            print(out)
            print(json.dumps({k: report[k] for k in ("passed", "networkRestored", "originalRestored") if k in report}))
raise SystemExit(0 if report["passed"] else 1)
