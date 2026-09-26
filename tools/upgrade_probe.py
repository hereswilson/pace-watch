"""Replace an installed baseline APK without clearing data, then verify the fixture.

Uses production storage fixtures on emulator installations. Optimized watch upgrades
run public UI checks before a separate debug-only private inspection.
"""
import argparse
import hashlib
import json
import os
import re
from pathlib import Path
import subprocess
import uuid
import time

parser = argparse.ArgumentParser()
parser.add_argument("--serial", required=True)
parser.add_argument("--module", choices=["app", "phone"], required=True)
parser.add_argument("--baseline-apk", required=True, type=Path)
parser.add_argument("--candidate-apk", required=True, type=Path)
parser.add_argument("--test-apk", required=True, type=Path)
parser.add_argument("--report", required=True, type=Path)
parser.add_argument("--optimized-watch", action="store_true",
                    help="Use the external UI host before separate debug private inspection")
parser.add_argument("--baseline-test-apk", type=Path)
parser.add_argument("--inspection-apk", type=Path)
args = parser.parse_args()
root = Path(__file__).resolve().parents[1]
if args.optimized_watch and (args.module != "app" or not args.baseline_test_apk or not args.inspection_apk):
    parser.error("Optimized watch needs app, baseline-test-apk and inspection-apk")
adb = os.environ["ADB"]


def call(*words):
    return subprocess.check_output([adb, "-s", args.serial, *map(str, words)], text=True, encoding="utf-8", timeout=180)


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


assert args.serial.startswith("emulator-")
assert call("shell", "getprop", "ro.kernel.qemu").strip() == "1", "Emulator required"
watch = "feature:android.hardware.type.watch" in call("shell", "pm", "list", "features")
assert watch == (args.module == "app"), "Incorrect emulator form factor"
assert digest(args.baseline_apk) != digest(args.candidate_apk), "Must replace a different build"
if args.optimized_watch:
    assert not call("shell", "pm", "list", "packages", "dev.wilson.pacewatch").strip(), "Use a fresh disposable emulator"
    network = {key: call("shell", "settings", "get", "global", key).strip()
               for key in ("wifi_on", "mobile_data", "airplane_mode_on")}
    assert all(value in ("0", "1") for value in network.values())

token = str(uuid.uuid4())
report = {"token": token, "serial": args.serial, "passed": False,
          "baselineSha256": digest(args.baseline_apk), "candidateSha256": digest(args.candidate_apk),
          "testSha256": digest(args.test_apk), "phases": [],
          "module": args.module,
          "limits": ["Emulator only", "Same schema app replacement",
                     "Not an OS installer power-loss test or a schema-version migration",
                     "Synthetic account and unscheduled upload; no live Runna verification"]}


def installed_digest():
    for attempt in range(3):
        try:
            location = call("shell", "pm", "path", "dev.wilson.pacewatch").strip()
            if location.startswith("package:"):
                break
        except subprocess.CalledProcessError:
            if attempt == 2:
                raise
        time.sleep(0.5)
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
                  "-e", "upgradeUiRecovered", "true" if args.optimized_watch and value == "verify" else "false",
                  "dev.wilson.pacewatch.test/androidx.test.runner.AndroidJUnitRunner")
    args.report.with_name(value + ".txt").write_text(result, encoding="utf-8")
    assert "OK (1 test)" in result, result
    report["phases"].append(value)
    print(value + " passed", flush=True)


def version():
    return int(re.search(r"versionCode=(\d+)", call("shell", "dumpsys", "package", "dev.wilson.pacewatch")).group(1))


args.report.parent.mkdir(parents=True, exist_ok=True)
try:
    if args.optimized_watch:
        report["networkBefore"] = network
        call("shell", "cmd", "connectivity", "airplane-mode", "enable")
        call("shell", "svc", "wifi", "disable")
        call("shell", "svc", "data", "disable")
        report["screenTimeoutBefore"] = call("shell", "settings", "get", "system", "screen_off_timeout").strip()
        call("shell", "settings", "put", "system", "screen_off_timeout", "600000")
    baseline_flags = ["-r", "-g"] if args.optimized_watch else ["-r"]
    assert "Success" in call("install", *baseline_flags, args.baseline_apk)
    assert installed_digest() == report["baselineSha256"]
    report["baselineVersion"] = version()
    preparation_test = args.baseline_test_apk if args.optimized_watch else args.test_apk
    assert "Success" in call("install", "-r", preparation_test)
    report["preparationTestSha256"] = digest(preparation_test)
    phase("prepare")
    call("shell", "am", "force-stop", "dev.wilson.pacewatch")
    assert "Success" in call("install", "-r", args.candidate_apk)
    assert installed_digest() == report["candidateSha256"]
    report["candidateVersion"] = version()
    assert report["candidateVersion"] > report["baselineVersion"], "Must upgrade versionCode"
    if args.optimized_watch:
        mapping = root / "app/build/outputs/mapping/release/mapping.txt"
        assert any(line.startswith("dev.wilson.pacewatch.") and " -> " in line
                   and line.split(" -> ")[0] != line.split(" -> ")[1].rstrip(":")
                   for line in mapping.read_text(encoding="utf-8").splitlines())
        report["mappingSha256"] = digest(mapping)
        host = "dev.wilson.pacewatch.releaseprobe"
        for package, relative in (
            (host, "release-probe/build/outputs/apk/debug/release-probe-debug.apk"),
            (host + ".test", "release-probe/build/outputs/apk/androidTest/debug/release-probe-debug-androidTest.apk"),
        ):
            path = root / relative
            assert "Success" in call("install", "-r", path)
            remote = call("shell", "pm", "path", package).strip().removeprefix("package:")
            assert call("shell", "sha256sum", remote).split()[0] == digest(path)
            report.setdefault("hostArtifacts", {})[package] = digest(path)
        result = call("shell", "am", "instrument", "-w", "-e", "class",
                      host + ".ReleaseFlowTest#upgradedReleasePreservesHistorySettingsAndRecovery",
                      host + ".test/androidx.test.runner.AndroidJUnitRunner")
        args.report.with_name("release-ui.txt").write_text(result, encoding="utf-8")
        captures = []
        for name in ("upgrade.json", "upgrade-target.png", "upgrade-saved.png", "upgrade-interrupted.png", "upgrade-recovered.png"):
            fetched = subprocess.run([adb, "-s", args.serial, "exec-out", "run-as", host, "cat",
                                      "files/release-acceptance/" + name], capture_output=True, timeout=30)
            if fetched.returncode == 0:
                if name.endswith(".png"):
                    assert fetched.stdout.startswith(b"\x89PNG\r\n\x1a\n"), "Invalid capture: " + name
                args.report.with_name(name).write_bytes(fetched.stdout)
                captures.append(name)
        assert "OK (1 test)" in result, result
        assert len(captures) == 5, "Missing upgrade evidence: " + str(captures)
        journey = json.loads(args.report.with_name("upgrade.json").read_text(encoding="utf-8"))
        assert journey["passed"] is True
        report["optimizedUiPassed"] = True
        # Upgrade and first runtime verification are complete before any debug install.
        call("shell", "am", "force-stop", "dev.wilson.pacewatch")
        assert "Success" in call("install", "-r", args.inspection_apk)
        assert installed_digest() == digest(args.inspection_apk)
        report["inspectionSha256"] = digest(args.inspection_apk)
        assert "Success" in call("install", "-r", args.test_apk)
    phase("verify")
    if args.optimized_watch:
        for path in ("no_backup/runna-session.enc", "files/upgrade-fixture.json"):
            assert call("shell", "run-as", "dev.wilson.pacewatch", "test", "!", "-e", path) == ""
        report["syntheticAccountRemoved"] = True
        assert "Success" in call("install", "-r", args.candidate_apk)
        assert installed_digest() == report["candidateSha256"]
        call("shell", "am", "force-stop", "dev.wilson.pacewatch")
        assert "RunService" not in call("shell", "dumpsys", "activity", "services", "dev.wilson.pacewatch")
        report["optimizedCandidateRestored"] = True
        call("shell", "cmd", "connectivity", "airplane-mode", "enable" if network["airplane_mode_on"] == "1" else "disable")
        call("shell", "svc", "wifi", "enable" if network["wifi_on"] == "1" else "disable")
        call("shell", "svc", "data", "enable" if network["mobile_data"] == "1" else "disable")
        call("shell", "settings", "put", "system", "screen_off_timeout", report["screenTimeoutBefore"])
        report["networkAfter"] = {key: call("shell", "settings", "get", "global", key).strip() for key in network}
        assert report["networkAfter"] == network
        assert call("shell", "settings", "get", "system", "screen_off_timeout").strip() == report["screenTimeoutBefore"]
        report["limits"].append("Private verification follows debug reinstall; public release UI runs first; failure intentionally leaves this fresh emulator offline for diagnosis")
    report["passed"] = True
finally:
    args.report.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
print("Install-over upgrade passed; no uninstall or data clear", flush=True)
