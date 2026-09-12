"""Verify the platform backup opt-out in both compiled release APKs."""
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys

root = Path(__file__).resolve().parents[1]
aapt = sys.argv[1]
domains = {"root", "file", "database", "sharedpref", "external", "device_root",
           "device_file", "device_database", "device_sharedpref"}
results = []
for relative in ("app/build/outputs/apk/release/app-release.apk",
                 "phone/build/outputs/apk/release/phone-release-unsigned.apk"):
    apk = root / relative
    def dump(*args):
        return subprocess.check_output([aapt, "dump", *args[:1], str(apk), *args[1:]], text=True, encoding="utf-8")
    manifest = dump("xmltree", "--file", "AndroidManifest.xml")
    assert re.search(r"android:allowBackup\([^)]*\)=false", manifest), relative
    reference = re.search(r"android:dataExtractionRules\([^)]*\)=@(0x[0-9a-f]+)", manifest)
    assert reference, relative
    resources = dump("resources")
    resource = re.search(r"resource " + reference[1] + r" xml/data_extraction_rules\s+\(\) \(file\) (\S+) type=XML", resources)
    assert resource, relative
    rules = dump("xmltree", "--file", resource[1])
    elements = re.findall(r"^\s*E: ([\w-]+)", rules, re.M)
    assert elements == ["data-extraction-rules", "cloud-backup"] + ["exclude"] * 9 + ["device-transfer"] + ["exclude"] * 9, elements
    for section in re.split(r"E: (?:cloud-backup|device-transfer) \(line=\d+\)", rules)[1:]:
        found = re.findall(r'A: domain="([^"]+)"', section)
        paths = re.findall(r'A: path="([^"]+)"', section)
        assert len(found) == 9 and set(found) == domains and paths == ["."] * 9, relative
    results.append({"apk": relative, "sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
                    "allowBackup": False, "resource": resource[1],
                    "cloud_backup_excluded_domains": sorted(domains),
                    "device_transfer_excluded_domains": sorted(domains), "passed": True})
print(json.dumps({"scope": "Compiled release manifests and XML configuration; no actual cloud restore or manufacturer device transfer tested.",
                  "artifacts": results}, indent=2))
