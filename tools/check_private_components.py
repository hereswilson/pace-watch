"""Exercise private release components from the separate emulator shell UID."""
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import zipfile

root = Path(__file__).resolve().parents[1]
adb = sys.argv[1]
package = "dev.wilson.pacewatch"
results = []
for serial, module, relative, probes in [
    ("emulator-5554", "app", "app/build/outputs/apk/release/app-release.apk", [
        ("start", ".RunnaConnectionActivity"), ("startservice", ".platform.RunService")]),
    ("emulator-5556", "phone", "build/verification/phone-release-local-security.apk", [
        ("start", ".phone.AccountActivity")]),
]:
    def call(*args):
        result = subprocess.run([adb, "-s", serial, *args], capture_output=True, encoding="utf-8", timeout=120)
        return result.returncode, result.stdout + result.stderr
    def ok(*args):
        code, output = call(*args)
        assert code == 0, (args, output)
        return output
    assert ok("shell", "getprop", "ro.kernel.qemu").strip() == "1"
    is_watch = "feature:android.hardware.type.watch" in ok("shell", "pm", "list", "features")
    assert is_watch == (module == "app")
    uid = ok("shell", "id")
    assert uid.startswith("uid=2000(shell)"), uid
    assert "RunService" not in ok("shell", "dumpsys", "activity", "services", package)
    apk = root / relative
    source_digest = None
    if module == "phone":
        unsigned = root / "phone/build/outputs/apk/release/phone-release-unsigned.apk"
        with zipfile.ZipFile(unsigned) as source, zipfile.ZipFile(apk) as signed:
            assert all(source.read(name) == signed.read(name) for name in source.namelist()), "Signed copy does not match current phone build"
        source_digest = hashlib.sha256(unsigned.read_bytes()).hexdigest()
    assert "Success" in ok("install", "-r", str(apk))
    installed = ok("shell", "pm", "path", package).strip().removeprefix("package:")
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    assert ok("shell", "sha256sum", installed).split()[0] == digest
    info = ok("shell", "dumpsys", "package", package)
    app_uid = re.search(r"^package:dev\.wilson\.pacewatch uid:(\d+)$", ok("shell", "pm", "list", "packages", "-U", package), re.M)
    assert app_uid and int(app_uid[1]) != 2000
    flags = re.search(r"pkgFlags=\[([^]]*)\]", info)
    assert flags and "DEBUGGABLE" not in flags[1], "Release must not be debuggable"
    attempts = []
    for operation, component in probes:
        code, output = call("shell", "am", operation, "-n", package + "/" + component)
        assert "not exported" in output.lower(), (component, output)
        assert "2000" in output or operation == "startservice", output
        attempts.append({"component": component, "operation": operation, "exit_code": code, "output": output.strip(), "rejected_as_not_exported": True})
    service_state = ok("shell", "dumpsys", "activity", "services", package)
    process_code, process_output = call("shell", "pidof", package)
    assert process_code == 1 and not process_output.strip(), process_output
    if "RunService" in service_state:
        assert "app=null" in service_state and "startForegroundCount=0" in service_state, service_state
    # Remove only the inert framework record after proving no app process exists.
    ok("shell", "am", "force-stop", package)
    assert "RunService" not in ok("shell", "dumpsys", "activity", "services", package)
    results.append({"serial": serial, "api": ok("shell", "getprop", "ro.build.version.sdk").strip(),
                    "apk": relative, "sha256": digest, "unsigned_source_sha256": source_digest, "caller_uid": 2000, "app_uid": int(app_uid[1]),
                    "installed_bytes_verified": True, "debuggable": False, "attempts": attempts, "no_app_process_started": True, "service_state_after_denial": service_state, "inert_record_cleared": True})
report = {"scope": "Release artifacts on local emulators; Android non-exported component rejection from shell UID. No app-data clearing, real credentials, recording or upload. Not a third-party app Binder callback test.", "passed": True, "results": results}
(root / "verification/private-component-runtime.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
print("PASS: three private-component attempts rejected on identified installed release APKs; no recorder started.")
