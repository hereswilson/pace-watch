"""Check the reviewed exported-component boundary in compiled release manifests."""
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import zipfile

root = Path(__file__).resolve().parents[1]
aapt = sys.argv[1]
common = {
    "androidx.work.impl.background.systemjob.SystemJobService": "android.permission.BIND_JOB_SERVICE",
    "androidx.work.impl.diagnostics.DiagnosticsReceiver": "android.permission.DUMP",
    "androidx.profileinstaller.ProfileInstallReceiver": "android.permission.DUMP",
}
expected = {
    "app": {**common, "dev.wilson.pacewatch.MainActivity": None,
            "dev.wilson.pacewatch.platform.MusicAccessService": "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE",
            "androidx.health.services.client.VersionApiService": "com.google.android.wearable.healthservices.permission.PASSIVE_DATA_BINDING"},
    "phone": {**common, "dev.wilson.pacewatch.phone.MainActivity": None,
              "dev.wilson.pacewatch.phone.platform.BackupListener": None},
}
results = []
for module, filename in (("app", "app-release.apk"), ("phone", "phone-release-unsigned.apk")):
    apk = root / module / "build/outputs/apk/release" / filename
    manifest = subprocess.check_output([aapt, "dump", "xmltree", str(apk), "--file", "AndroidManifest.xml"], encoding="utf-8")
    assert not re.search(r"android:debuggable\([^)]*\)=true", manifest), module
    components = []
    for element in re.finditer(r"^([ ]*)E: (activity|activity-alias|service|receiver|provider) .*$", manifest, re.M):
        tail = manifest[element.end():]
        end = re.search(r"^ {0," + str(len(element[1])) + r"}E:", tail, re.M)
        block = tail[:end.start()] if end else tail
        attributes = dict(re.findall(r'android:(name|exported|permission)\([^)]*\)=("[^"]*"|true|false)', block.split("E:")[0]))
        attributes = {key: value.strip('"') for key, value in attributes.items()}
        assert "name" in attributes and "exported" in attributes, attributes
        components.append({"kind": element[2], **attributes})
    exported = {c["name"]: c.get("permission") for c in components if c["exported"] == "true"}
    assert exported == expected[module], exported
    private = (["dev.wilson.pacewatch.platform.RunService", "dev.wilson.pacewatch.RunnaConnectionActivity"]
               if module == "app" else ["dev.wilson.pacewatch.phone.AccountActivity"])
    assert all(any(c["name"] == name and c["exported"] == "false" for c in components) for name in private)
    with zipfile.ZipFile(apk) as archive:
        assert all(b"Section transition index=" not in archive.read(name) for name in archive.namelist() if name.endswith(".dex"))
    results.append({"apk": apk.relative_to(root).as_posix(), "sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
                    "components": components, "debuggable": False, "removed_distance_log_absent": True, "passed": True})
print(json.dumps({"scope": "Compiled component configuration and absence of the removed diagnostic; not a runtime unauthorized-caller or comprehensive log-leak test.", "artifacts": results}, indent=2))
