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
    if file.suffix in {".jar", ".zip"}:
        if name not in {"gradle/wrapper/gradle-wrapper.jar", "phone/src/androidTest/assets/watch-backup.zip"}:
            errors.append(name + ": unreviewed binary archive")
        continue
    data = file.read_bytes()
    try:
        decoded = data.decode("utf-8-sig")
    except UnicodeDecodeError:
        errors.append(name + ": text is not valid UTF-8")
        continue
    # Specific corruption signatures, not an ASCII-only restriction on user-facing text.
    if any(marker in decoded for marker in ["\u00c2\u00b7", "\u00e2\u20ac\u201d", "\u00e2\u20ac\u201c"]):
        errors.append(name + ": suspected UTF-8 mojibake")
    for pattern in [rb"eyJ[A-Za-z0-9_-]{35,}\.[A-Za-z0-9_-]{35,}\.[A-Za-z0-9_-]{20,}", rb"AKIA[0-9A-Z]{16}", rb"-----BEGIN [A-Z ]*PRIVATE KEY-----"]:
        if re.search(pattern, data): errors.append(name + ": credential pattern")
jar = root / "gradle/wrapper/gradle-wrapper.jar"
if hashlib.sha256(jar.read_bytes()).hexdigest() != "3b8a25775a69158b5ad2b1d17a80a88dc7b40a352a73eb27d06c612a7ce68e98":
    errors.append("Gradle wrapper checksum mismatch")
if errors: raise SystemExit("\n".join(errors))
print(f"Repository guard passed ({len(paths)} files); pattern scan is not a complete secret audit.")
