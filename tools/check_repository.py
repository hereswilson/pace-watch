"""Local staged/tracked source guard. No network access; never prints matched secrets."""
from pathlib import Path
import hashlib, re, subprocess, sys
root = Path(__file__).resolve().parents[1]
mode = ["diff", "--cached", "--name-only", "--diff-filter=ACM"] if "--staged" in sys.argv else ["ls-files"]
paths = subprocess.check_output(["git", "-c", "safe.directory=" + root.as_posix(), "-C", str(root), *mode], text=True).splitlines()
errors = []
for name in paths:
    file = root / name
    if not file.is_file(): continue
    if any(part in {"recordings", "runna-probe", "audit", "ui-review"} for part in file.relative_to(root).parts) or file.suffix in {".enc", ".dpapi", ".jks", ".pem", ".apk"} or file.name in {"local.properties", "runna-training-plan.json", "upload-test.json"}:
        errors.append(name + ": private/generated path")
    if file.suffix in {".jar", ".zip"}: continue
    data = file.read_bytes()
    for pattern in [rb"eyJ[A-Za-z0-9_-]{35,}\.[A-Za-z0-9_-]{35,}\.[A-Za-z0-9_-]{20,}", rb"AKIA[0-9A-Z]{16}", rb"-----BEGIN [A-Z ]*PRIVATE KEY-----"]:
        if re.search(pattern, data): errors.append(name + ": credential pattern")
jar = root / "gradle/wrapper/gradle-wrapper.jar"
if hashlib.sha256(jar.read_bytes()).hexdigest() != "2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046":
    errors.append("Gradle wrapper checksum mismatch")
if errors: raise SystemExit("\n".join(errors))
print(f"Repository guard passed ({len(paths)} files); pattern scan is not a complete secret audit.")
