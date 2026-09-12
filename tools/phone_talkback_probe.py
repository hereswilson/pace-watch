"""Opt-in real TalkBack test on the phone emulator; restores accessibility and text settings."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import time

root = Path(__file__).resolve().parents[1]
adb = os.environ.get("ADB") or shutil.which("adb")
if not adb: raise SystemExit("Set ADB")
out = root / "build/verification/phone-talkback"
out.mkdir(parents=True, exist_ok=True)

def call(*args, binary=False):
    return subprocess.check_output([adb, "-s", "emulator-5556", *args], text=not binary, timeout=120)

assert call("shell", "getprop", "ro.kernel.qemu").strip() == "1"
assert "feature:android.hardware.type.watch" not in call("shell", "pm", "list", "features")
assert "1080x2400" in call("shell", "wm", "size"), "Recorded touch geometry required"
keys = [("secure", "enabled_accessibility_services"), ("secure", "accessibility_enabled"), ("secure", "touch_exploration_enabled"), ("system", "font_scale")]
original = {key: call("shell", "settings", "get", *key).strip() for key in keys}
(out / "results.json").unlink(missing_ok=True)
try:
    assert "Success" in call("install", "-r", str(root / "phone/build/outputs/apk/androidTest/debug/phone-debug-androidTest.apk"))
    service = "com.google.android.marvin.talkback/.TalkBackService"
    existing = original[keys[0]]
    services = [] if existing in ("null", "") else existing.split(":")
    if service not in services: services.append(service)
    call("shell", "settings", "put", *keys[0], ":".join(services))
    call("shell", "settings", "put", *keys[1], "1")
    call("shell", "settings", "put", *keys[2], "1")
    call("shell", "settings", "put", *keys[3], "1.0")
    time.sleep(3)
    result = call("shell", "am", "instrument", "-w", "-e", "class", "dev.wilson.pacewatch.phone.PhoneTalkBackTest", "dev.wilson.pacewatch.test/androidx.test.runner.AndroidJUnitRunner")
    (out / "instrumentation.txt").write_text(result, encoding="utf-8")
    print(result, flush=True)
    assert "OK (1 test)" in result, "TalkBack acceptance failed"
    (out / "feedback.png").write_bytes(call("exec-out", "run-as", "dev.wilson.pacewatch", "cat", "files/phone-talkback.png", binary=True))
    (out / "results.json").write_text(json.dumps({"passed": True, "realTalkBack": True, "nextItemSwipe": True, "doubleTapSignInAndBack": True, "syntheticOnly": True, "speechQualityVerified": False}, indent=2))
finally:
    for key, value in original.items():
        call("shell", "settings", *( ["delete", *key] if value == "null" else ["put", *key, value] ))
    time.sleep(1)
    restored = {key: call("shell", "settings", "get", *key).strip() for key in keys}
    assert restored == original, "Emulator settings did not restore"
    print("Accessibility and font settings restored", flush=True)
