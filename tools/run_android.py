"""Install and run an already-built Android suite on an explicitly selected emulator."""
import argparse, os, re, shutil, subprocess
from pathlib import Path
root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--serial", required=True)
parser.add_argument("--module", choices=["app", "phone"], required=True)
parser.add_argument("--variant", choices=["debug", "release"], default="debug")
args = parser.parse_args()
adb = os.environ.get("ADB") or shutil.which("adb") or str(Path(os.environ["ANDROID_HOME"])/"platform-tools"/("adb.exe" if os.name=="nt" else "adb"))
def call(*words):return subprocess.check_output([adb,"-s",args.serial,*words],text=True,timeout=600)
assert call("shell","getprop","ro.kernel.qemu").strip()=="1", "Local gate only: select an emulator"
watch = "feature:android.hardware.type.watch" in call("shell","pm","list","features")
assert watch == (args.module == "app"), "Wrong module for selected emulator"
if watch and '.platform.RunService' in call('shell','dumpsys','activity','services','dev.wilson.pacewatch'):
    raise SystemExit('Existing recorder/preparation service must be left undisturbed')
for relative in [f"{args.module}/build/outputs/apk/{args.variant}/{args.module}-{args.variant}.apk",f"{args.module}/build/outputs/apk/androidTest/{args.variant}/{args.module}-{args.variant}-androidTest.apk"]:
    assert "Success" in call("install","-r","-g",str(root/relative))
options = ["-e","notAnnotation","dev.wilson.pacewatch.Diagnostic,dev.wilson.pacewatch.CrashProbe,dev.wilson.pacewatch.PlatformProbe,dev.wilson.pacewatch.UpgradeProbe"] if watch else ["-e", "notAnnotation", "dev.wilson.pacewatch.phone.UpgradeProbe,dev.wilson.pacewatch.phone.TalkBackProbe"]
result = call("shell","am","instrument","-w",*options,"dev.wilson.pacewatch.test/androidx.test.runner.AndroidJUnitRunner")
log = root/"build/verification"/(args.module+("-release" if args.variant == "release" else "")+"-android.txt")
log.parent.mkdir(parents=True,exist_ok=True);log.write_text(result,encoding="utf-8")
match = re.search(r"OK \((\d+) tests?\)",result)
if not match: print(result);raise SystemExit("Instrumentation did not report success")
print(args.module+": "+match.group(0))
