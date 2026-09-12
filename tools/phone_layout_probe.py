"""Synthetic account and real backup-home layout checks on the phone emulator only."""
import json
from pathlib import Path
import re
import sys
import time

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import review_ui as u

u.SERIAL = "emulator-5556"
u.OUT = Path(__file__).resolve().parents[1] / "build/verification/phone-layout"
u.OUT.mkdir(parents=True, exist_ok=True)
assert u.adb("shell", "getprop", "ro.kernel.qemu").strip() == b"1"
assert b"feature:android.hardware.type.watch" not in u.adb("shell", "pm", "list", "features")
original = u.adb("shell", "settings", "get", "system", "font_scale").decode().strip()
width, height = map(int, re.findall(r"(\d+)x(\d+)", u.adb("shell", "wm", "size").decode())[-1])
results = []
(u.OUT / "results.json").unlink(missing_ok=True)

def launch(name):
    u.adb("shell", "am", "force-stop", "dev.wilson.pacewatch")
    u.adb("shell", "am", "start", "-n", f"dev.wilson.pacewatch/dev.wilson.pacewatch.phone.{name}")
    time.sleep(1)

def bounds(node):
    return list(map(int, re.findall(r"\d+", node.get("bounds"))))

def reveal(label, kind="android.widget.Button"):
    for _ in range(12):
        for node in u.hierarchy().iter("node"):
            if node.get("text") == label and node.get("class") == kind:
                x1, y1, x2, y2 = bounds(node)
                if x2 > x1 and y2 > y1 and y1 > height * .04 and y2 < height * .94:
                    return node
        u.adb("shell", "input", "swipe", str(width//2), str(int(height*.80)), str(width//2), str(int(height*.32)), "400")
        time.sleep(.3)
    raise AssertionError(f"Control unreachable: {label}")

try:
    for scale in ("1.0", "1.3", "2.0"):
        u.adb("shell", "settings", "put", "system", "font_scale", scale)
        launch("MainActivity")
        assert "Pace Watch" in u.texts()
        u.shot(f"home-{scale}")
        reveal("Runna account")
        reveal("Check for watch transfers")
        u.shot(f"home-actions-{scale}")
        launch("AccountPreviewActivity")
        assert "Runna account" in u.texts()
        u.shot(f"account-top-{scale}")
        password = reveal("Runna password", "android.widget.EditText")
        x1, y1, x2, y2 = bounds(password)
        u.adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
        time.sleep(.7)
        ime = u.adb("shell", "dumpsys", "input_method").decode(errors="replace")
        assert "mInputShown=true" in ime or "isInputViewShown=true" in ime, "Keyboard did not open"
        u.shot(f"account-keyboard-{scale}")
        u.adb("shell", "input", "keyevent", "4")
        time.sleep(.4)
        reveal("Sign in")
        u.shot(f"account-actions-{scale}")
        reveal("Back")
        u.shot(f"account-bottom-{scale}")
        u.tap("Back")
        results.append({"fontScale": scale, "homeActionsReachable": True, "accountActionsReachable": True, "keyboardOpened": True})
        print(f"Phone layout {scale}: passed", flush=True)
    (u.OUT / "results.json").write_text(json.dumps({"passed": True, "size": [width,height], "cases": results, "scope": "Synthetic account layout, real home; no credentials entered or live service acceptance"}, indent=2))
finally:
    u.adb("shell", "settings", "put", "system", "font_scale", original)
