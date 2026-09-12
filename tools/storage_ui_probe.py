"""Emulator-only visibility checks for the production storage warning UI."""
import json
import argparse
from pathlib import Path
import re
import sys

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--scenario", choices=["storage-error", "buffer-limit"], default="storage-error")
scenario = parser.parse_args().scenario
sys.path.insert(0, str(root))
import review_ui as ui

assert ui.adb("shell", "getprop", "ro.kernel.qemu").strip() == b"1"
original_size = re.search(rb"Override size: (\d+x\d+)", ui.adb("shell", "wm", "size"))
original_density = re.search(rb"Override density: (\d+)", ui.adb("shell", "wm", "density"))
font = ui.adb("shell", "settings", "get", "system", "font_scale").decode().strip()
report = []
out = root / "build/verification" / ("storage-ui" if scenario == "storage-error" else "buffer-ui")
out.mkdir(parents=True, exist_ok=True)
(out / "result.json").unlink(missing_ok=True)
try:
    ui.adb("shell", "wm", "density", "320")
    for width in [192, 227]:
        ui.adb("shell", "wm", "size", f"{width*2}x{width*2}")
        for scale in ["1.0", "1.3"]:
            ui.adb("shell", "settings", "put", "system", "font_scale", scale)
            ui.launch(scenario)
            if scenario == "buffer-limit":
                assert "STOPPED" in ui.texts(), ui.texts()
                assert "Resume" not in ui.texts()
                assert any("protect unsaved data" in t for t in ui.texts())
                name = f"{width}-{scale}"
                (out / f"{name}-stopped.png").write_bytes(ui.adb("exec-out", "screencap", "-p"))
                ui.tap("Finish & save")
                ui.tap("Save")
                assert any("Saved on watch" in t or "SAVED ON WATCH" in t for t in ui.texts()), ui.texts()
                report.append({"widthDp": width, "fontScale": scale, "stoppedWithoutResume": True, "saveReachable": True})
                continue
            for label in ["Storage error: not saved", "Pause"]:
                nodes = [n for n in ui.hierarchy().iter("node") if n.get("text") == label]
                assert len(nodes) == 1, (width, scale, label, ui.texts())
                x1,y1,x2,y2 = map(int, re.findall(r"\d+", nodes[0].get("bounds")))
                assert 0 <= x1 < x2 <= width*2 and 0 <= y1 < y2 <= width*2
            name = f"{width}-{scale}"
            (out / f"{name}-running.png").write_bytes(ui.adb("exec-out", "screencap", "-p"))
            ui.tap("Pause")
            message = next((t for t in ui.texts() if "recent data is not saved" in t), None)
            assert message, ui.texts()
            (out / f"{name}-paused.png").write_bytes(ui.adb("exec-out", "screencap", "-p"))
            ui.tap("Resume")
            assert "Storage error: not saved" in ui.texts()
            report.append({"widthDp": width, "fontScale": scale, "runningWarningAndPauseVisible": True, "pausedWarningPresent": True})
finally:
    ui.adb("shell", "am", "force-stop", "dev.wilson.pacewatch")
    ui.adb("shell", "wm", "size", original_size.group(1).decode() if original_size else "reset")
    ui.adb("shell", "wm", "density", original_density.group(1).decode() if original_density else "reset")
    if font == "null": ui.adb("shell", "settings", "delete", "system", "font_scale")
    else: ui.adb("shell", "settings", "put", "system", "font_scale", font)
(out / "result.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
print(scenario + " UI passed in four screen/font configurations")
