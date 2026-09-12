"""Opt-in real TalkBack test on the phone emulator; restores accessibility and text settings."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import time
import queue
import threading

root = Path(__file__).resolve().parents[1]
adb = os.environ.get("ADB") or shutil.which("adb")
if not adb: raise SystemExit("Set ADB")
out = root / "build/verification/phone-talkback"
out.mkdir(parents=True, exist_ok=True)

def call(*args, binary=False):
    return subprocess.check_output([adb, "-s", "emulator-5556", *args], text=not binary, timeout=120)

def hardware_gesture(name):
    def touch(x, down):
        assert "OK" in call("emu", "event", "mouse", str(x), "1200", "0", str(down))
    if name == "next":
        try:
            # Each emulator event is a host ADB round trip. Dense steps can turn a
            # swipe into slow touch exploration on a loaded host.
            for x in (350, 550, 750):
                touch(x, 1)
                time.sleep(.01)
        finally: touch(750, 0)
    elif name == "doubleTap":
        for _ in range(2):
            try: touch(540, 1)
            finally: touch(540, 0)
            time.sleep(.08)
    else: raise AssertionError(f"Unknown gesture {name}")

def instrument():
    command = [adb, "-s", "emulator-5556", "shell", "am", "instrument", "-w", "-e", "class", "dev.wilson.pacewatch.phone.PhoneTalkBackTest", "dev.wilson.pacewatch.test/androidx.test.runner.AndroidJUnitRunner"]
    process = subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    lines = queue.Queue()
    def read():
        try:
            for line in process.stdout: lines.put(line)
        finally: lines.put(None)
    threading.Thread(target=read, daemon=True).start()
    output = []
    try:
        while True:
            line = lines.get(timeout=120)
            if line is None: break
            output.append(line)
            marker = "INSTRUMENTATION_STATUS: hardwareGesture="
            if marker in line:
                name = line.split(marker, 1)[1].strip()
                began = time.perf_counter()
                hardware_gesture(name)
                elapsed = time.perf_counter() - began
                output.append(f"Host hardware gesture {name}: {elapsed:.3f}s\n")
                print(f"Sent hardware gesture: {name} ({elapsed:.3f}s)", flush=True)
        process.wait(timeout=5)
        return "".join(output)
    finally:
        if process.poll() is None:
            process.terminate()
            process.wait(timeout=5)
        (out / "instrumentation.txt").write_text("".join(output), encoding="utf-8")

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
    result = instrument()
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
