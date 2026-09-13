"""Direct-keyboard regression for the API 37, 498px Wear emulator at 100% text.

Requires an installed release and initially unconfigured zones. Does not install
an APK or use a live account. Gboard coordinates are specific to this captured
emulator layout; other devices need a separate driver. ADB input text bypasses
Gboard composition and is deliberately not used. Failed runs retain UI state.
"""
import hashlib
import json
import re
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import review_ui as u

assert u.adb("shell", "getprop", "ro.kernel.qemu").strip() == b"1"
assert u.adb("shell", "getprop", "ro.build.version.sdk").strip() == b"37"
assert b"498x498" in u.adb("shell", "wm", "size")
assert float(u.adb("shell", "settings", "get", "system", "font_scale")) == 1.0
assert b"RunService" not in u.adb("shell", "dumpsys", "activity", "services", "dev.wilson.pacewatch")
assert b"DEBUGGABLE" not in u.adb("shell", "dumpsys", "package", "dev.wilson.pacewatch")
u.OUT = Path(__file__).resolve().parents[1] / "build/verification/zones-keyboard-regression" / str(time.time_ns())
u.OUT.mkdir(parents=True)
print(u.OUT, flush=True)
report = {"passed": False, "scope": __doc__}
try:
    package_path = u.adb("shell", "pm", "path", "dev.wilson.pacewatch").decode().strip().removeprefix("package:")
    installed = u.OUT / "installed.apk"
    u.adb("pull", package_path, str(installed))
    report["appSha256"] = hashlib.sha256(installed.read_bytes()).hexdigest()
    u.adb("shell", "input", "keyevent", "224")
    u.adb("shell", "am", "force-stop", "dev.wilson.pacewatch")
    u.adb("shell", "am", "start", "-n", "dev.wilson.pacewatch/.MainActivity")
    u.tap("Settings")
    u.tap("Heart-rate zones")
    field = next(n for n in u.hierarchy().iter("node") if n.get("class") == "android.widget.EditText")
    assert not field.get("text"), "Refusing to replace configured zones"
    bounds = list(map(int, re.findall(r"\d+", field.get("bounds"))))
    assert 100 <= bounds[1] < bounds[3] <= 430
    u.adb("shell", "input", "tap", "249", str((bounds[1] + bounds[3]) // 2))
    time.sleep(2)
    u.adb("shell", "input", "tap", "215", "145")
    time.sleep(1)
    u.shot("numeric-keyboard")
    keys = {"1": (67,220), "2": (157,220), "0": (430,292), ",": (215,368), "4": (343,220), "6": (67,292), "8": (249,292)}
    for character in "120,140,160,180":
        x, y = keys[character]
        u.adb("shell", "input", "tap", str(x), str(y))
        time.sleep(.12)
    u.shot("typed")
    u.adb("shell", "input", "tap", "414", "145")
    time.sleep(2)
    u.shot("done")
    assert "120,140,160,180" in u.texts(), "Done must return the exact draft without newline"
    ime = u.adb("shell", "dumpsys", "input_method")
    (u.OUT / "ime-after-done.txt").write_bytes(ime)
    assert b"mInputShown=false" in ime, "Done must dismiss the keyboard"
    u.tap("Save")
    u.tap("Heart-rate zones")
    assert "120,140,160,180" in u.texts(), "Saved boundaries must survive reopening"
    u.shot("reopened")
    u.tap("Clear")
    u.tap("Heart-rate zones")
    assert "Z2, Z3, Z4, Z5" in u.texts(), "Original unconfigured zones must be restored"
    u.tap("Cancel")
    report["passed"] = True
finally:
    (u.OUT / "result.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
print("Native Done, save/reopen, clear and restoration passed", flush=True)
