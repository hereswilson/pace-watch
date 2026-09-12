"""Synthetic account tap/reachability checks, not full-text visibility acceptance.
Native PhoneAccountUiTest + TextVisibilityTest supply text-layout checks.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import sys
import time

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import review_ui as u

parser = argparse.ArgumentParser()
parser.add_argument('--long-watch', action='store_true')
args = parser.parse_args()
u.SERIAL = "emulator-5556"
u.OUT = Path(__file__).resolve().parents[1] / ("build/verification/phone-long-watch-layout" if args.long_watch else "build/verification/phone-account-layout")
u.OUT.mkdir(parents=True, exist_ok=True)
assert u.adb("shell", "getprop", "ro.kernel.qemu").strip() == b"1"
assert b"feature:android.hardware.type.watch" not in u.adb("shell", "pm", "list", "features")
assert re.findall(r"(\d+)x(\d+)", u.adb("shell", "wm", "size").decode())[-1] == ("1080", "2400"), "This touch fixture requires the recorded phone geometry"
insets = u.adb("shell", "dumpsys", "window").decode(errors="replace")
assert "type=statusBars frame=[0,0][1080,136] visible=true" in insets and "type=navigationBars frame=[0,2337][1080,2400] visible=true" in insets, "System-bar geometry changed; update fixture before tapping"
if args.long_watch:
    apk = Path(__file__).resolve().parents[1] / "phone/build/outputs/apk/debug/phone-debug.apk"
    assert b"Success" in u.adb("install", "-r", str(apk))
original = u.adb("shell", "settings", "get", "system", "font_scale").decode().strip()
(u.OUT / "results.json").unlink(missing_ok=True)

def find(label, kind=None, up=False):
    for direction in (up, not up):
        for _ in range(7):
            for node in u.hierarchy().iter("node"):
                if label.casefold() in node.get("text", "").casefold() and (kind is None or node.get("class") == kind):
                    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
                    if x2 > x1 and y2 > y1 and y1 >= 136 and y2 <= 2337:
                        return node
            y1, y2 = (650, 1850) if direction else (1850, 650)
            u.adb("shell", "input", "swipe", "540", str(y1), "540", str(y2), "350")
            time.sleep(.25)
    raise AssertionError(f"Unreachable {label}")

def tap(label):
    node = find(label, "android.widget.Button")
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
    u.adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
    time.sleep(.8)

def fill(label, value):
    node = find(label, "android.widget.EditText", up=True)
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
    u.adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
    u.adb("shell", "input", "keycombination", "113", "29")
    u.adb("shell", "input", "text", value)
    u.adb("shell", "input", "keyevent", "4")
    time.sleep(.3)

results = []
try:
    for scale in (("2.0", "1.0", "1.3") if args.long_watch else ("2.0", "1.3")):
        u.adb("shell", "settings", "put", "system", "font_scale", scale)
        u.adb("shell", "am", "force-stop", "dev.wilson.pacewatch")
        if args.long_watch:
            name = "Samsung Galaxy Watch Ultra - Wilson's marathon training watch"
            u.adb("shell", "am", "start", "-n", "dev.wilson.pacewatch/dev.wilson.pacewatch.phone.AccountPreviewActivity", "--es", "scenario", "long-watch")
            time.sleep(1)
            tap("Find watch")
            tap("Link " + name)
            u.shot(f"long-dialog-{scale}")
            find("Watch: " + name, "android.widget.TextView")
            find("Link watch", "android.widget.Button")
            find("Cancel", "android.widget.Button")
            tap("Cancel")
            find("Link " + name, "android.widget.Button")
            tap("Link " + name)
            tap("Link watch")
            find("The watch verified and saved", up=True)
            u.shot(f"linked-{scale}")
            tap("Back")
            results.append({"fontScale": scale, "passed": True})
            print(f"Long watch confirmation {scale}: passed", flush=True)
            continue
        u.adb("shell", "am", "start", "-n", "dev.wilson.pacewatch/dev.wilson.pacewatch.phone.AccountPreviewActivity")
        time.sleep(1)
        fill("Runna email", "synthetic@example.com")
        fill("Runna password", "synthetic-password")
        tap("Sign in")
        find("Account saved on phone", up=True)
        u.shot(f"signed-in-{scale}")
        fill("synthetic@example.com", "failure-service@example.com")
        fill("Runna password", "synthetic-password")
        tap("Sign in")
        find("Your previously saved session has been kept.", up=True)
        u.shot(f"replacement-error-{scale}")
        tap("Check connection")
        find("Connection verified.", up=True)
        tap("Find watch")
        tap("Link Samsung test watch")
        find("This replaces any Runna account", up=True)
        u.shot(f"link-dialog-{scale}")
        tap("Cancel")
        tap("Link Samsung test watch")
        tap("Link watch")
        find("The watch verified and saved", up=True)
        tap("Sign out on phone")
        find("Removes this phone's saved Runna session.", up=True)
        u.shot(f"signout-dialog-{scale}")
        tap("Keep account")
        tap("Sign out on phone")
        tap("Sign out")
        find("Signed out on this phone.", up=True)
        u.shot(f"signed-out-{scale}")
        results.append({"fontScale": scale, "passed": True})
        print(f"Enlarged account flow {scale}: passed", flush=True)
    (u.OUT / "results.json").write_text(json.dumps({"fullTextVisibilityVerified": False, "cases": results, "syntheticOnly": True, "liveService": False}, indent=2))
finally:
    if args.long_watch:
        (u.OUT / "results.json").write_text(json.dumps({"fullTextVisibilityVerified": False, "passed": len(results)==3, "cases": results, "apkSha256": hashlib.sha256(apk.read_bytes()).hexdigest(), "scope": "Synthetic long-watch confirmation and cancel/retry via actual taps; no account transport."}, indent=2))
        u.adb("shell", "am", "force-stop", "dev.wilson.pacewatch")
    if original == "null": u.adb("shell", "settings", "delete", "system", "font_scale")
    else: u.adb("shell", "settings", "put", "system", "font_scale", original)
