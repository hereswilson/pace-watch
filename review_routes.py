"""Synthetic route UI flow at normal and enlarged fonts. Emulator only."""
import review_ui as u
assert u.adb("shell", "getprop", "ro.kernel.qemu").strip() == b"1"
original = u.adb("shell", "settings", "get", "system", "screen_off_timeout").decode().strip()
try:
    u.adb("shell", "settings", "put", "system", "screen_off_timeout", "600000")
    for scale in ["1.0", "1.3"]:
        u.adb("shell", "settings", "put", "system", "font_scale", scale)
        for scenario in ["finished", "finished-old"]:
            u.launch(scenario);u.reveal("View route");u.tap("View route")
            assert "RECORDED ROUTE" in u.texts()
            assert "North up | GPS trace" in u.texts()
            if scenario=="finished-old":assert "No usable GPS points were saved." in u.texts()
            u.shot("route-" + scenario + "-" + scale)
            u.reveal("Back to summary");u.tap("Back to summary")
            assert "SAVED ON WATCH" in u.texts()
finally:
    u.adb("shell", "settings", "put", "system", "font_scale", "1.0")
    if original == "null":u.adb("shell", "settings", "delete", "system", "screen_off_timeout")
    else:u.adb("shell", "settings", "put", "system", "screen_off_timeout", original)
print("Route UI passed at fonts 1.0 and 1.3")
