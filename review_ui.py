"""Emulator-only UI checks. Requires a debug APK installed on emulator-5554."""
import json, re, subprocess, time, os, shutil
from pathlib import Path
import xml.etree.ElementTree as ET
ADB = Path(os.environ.get("ADB") or shutil.which("adb") or str(Path(os.environ.get("ANDROID_HOME", "")) / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb")))
SERIAL = "emulator-5554"
OUT = Path(__file__).parent / "ui-review"
OUT.mkdir(exist_ok=True)

def adb(*args):
    return subprocess.check_output([str(ADB), "-s", SERIAL, *args], timeout=30)

def launch(scenario):
    adb("shell", "input", "keyevent", "224")
    adb("shell", "am", "force-stop", "dev.wilson.pacewatch")
    adb("shell", "am", "start", "-n", "dev.wilson.pacewatch/.PreviewActivity", "--es", "scenario", scenario)
    time.sleep(1.5)

def hierarchy():
    # Never accept a stale XML file after a transient accessibility-dump failure.
    for attempt in range(3):
        adb("shell", "rm", "-f", "/sdcard/pace-ui.xml")
        output=adb("shell", "uiautomator", "dump", "/sdcard/pace-ui.xml")
        if b"dumped to" in output:
            return ET.fromstring(adb("shell", "cat", "/sdcard/pace-ui.xml"))
        time.sleep(.5)
    raise AssertionError("Accessibility hierarchy unavailable after three fresh attempts")

def texts():
    return [n.get("text") for n in hierarchy().iter("node") if n.get("text")]

def tap(label):
    nodes=[n for n in hierarchy().iter("node") if n.get("text", "").casefold()==label.casefold()]
    if not nodes:
        reveal(label)
        nodes=[n for n in hierarchy().iter("node") if n.get("text", "").casefold()==label.casefold()]
    assert nodes, (label,texts())
    n=nodes[0]; x1,y1,x2,y2=map(int,re.findall(r"\d+",n.get("bounds")))
    adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2));time.sleep(.35)

def checked(label):
    tree = hierarchy()
    parents = {child: parent for parent in tree.iter() for child in parent}
    node = next(n for n in tree.iter('node') if n.get('text') == label)
    while node.get('checkable') != 'true':
        node = parents[node]
    return node.get('checked') == 'true'


def shot(name):
    OUT.joinpath(name+".xml").write_bytes(ET.tostring(hierarchy()))
    OUT.joinpath(name+".png").write_bytes(adb("exec-out","screencap","-p"))

def swipe():
    adb("shell","input","swipe","249","390","249","130","450");time.sleep(.4)

def reveal(label):
    for _ in range(8):
        if any(t.casefold()==label.casefold() for t in texts()): return
        swipe()
    raise AssertionError((label,texts()))

def main(smoke=True):
    assert adb("shell","getprop","ro.kernel.qemu").strip()==b"1", "Must be an emulator"
    adb("shell","settings","put","system","font_scale","1.0")
    for scenario, expected in [("ready","Start run"),("running","On pace"),("fast","Slow down"),("slow","Speed up"),("stale","Waiting for speed"),("gps-low","Waiting for speed"),("paused","Resume"),("complete","Sections complete"),("finished","SAVED ON WATCH")] if smoke else []:
        launch(scenario);assert expected in texts(),(scenario,texts());shot(scenario);print("Checked",scenario,flush=True)
    launch("running");tap("Pause");assert "PAUSED" in texts();tap("Resume");assert "On pace" in texts()
    tap("Pause");tap("Finish & save");shot("finish-confirm");tap("Cancel");assert "PAUSED" in texts()
    tap("Finish & save");tap("Save");assert "SAVED ON WATCH" in texts();shot("saved-after-flow")
    tap("Done");assert "Start run" in texts()
    reveal("Saved runs");shot("ready-menu");tap("Saved runs");shot("history")
    entries=[t for t in texts() if "Tempo run" in t];assert entries
    tap(entries[0]);assert "SAVED ON WATCH" in texts();reveal("Delete from watch");shot("saved-actions")
    tap("Delete from watch");tap("Cancel");assert "Delete from watch" in texts()
    tap("Delete from watch");tap("Delete");assert "SAVED RUNS" in texts()
    remaining_flows()

def remaining_flows():
    launch("running");reveal("148 bpm");shot("totals");assert "148 bpm" in texts()
    launch("paused");swipe();shot("paused-actions");tap("Discard recording");shot("discard-confirm");tap("Cancel")
    tap("Discard recording");tap("Discard");assert "Start run" in texts()
    launch("ambient");shot("ambient")
    adb("shell","settings","put","system","font_scale","1.3")
    launch("running");shot("running-large-font");swipe();shot("running-large-font-scroll")
    adb("shell","settings","put","system","font_scale","1.0")
    launch("running")
    OUT.joinpath("result.json").write_text(json.dumps({"passed":True,"device":SERIAL,"display":"498x498, 340dpi, round","android":"17 / Wear OS 7","fontScales":[1.0,1.3],"scope":"Actual UI with simulated recorder; no sensor or network validation"},indent=2))
    print("UI flow checks passed")

if __name__=="__main__":
    import sys
    original=adb("shell","settings","get","system","screen_off_timeout").decode().strip()
    try:
        adb("shell","settings","put","system","screen_off_timeout","600000")
        if "--tail" in sys.argv:remaining_flows()
        else:main("--flows" not in sys.argv)
        print("Main UI flows passed",flush=True)
    finally:
        adb("shell","settings","put","system","font_scale","1.0")
        if original=="null":adb("shell","settings","delete","system","screen_off_timeout")
        else:adb("shell","settings","put","system","screen_off_timeout",original)


