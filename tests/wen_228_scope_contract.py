"""2.2.8 owner-approved scope; everything else stays byte-identical to 2.2.7."""
from pathlib import Path
import subprocess
ROOT=Path(__file__).resolve().parents[1]
BASE="e15dc3f2f6648fd49dbf7a37d84cbbed1aa20a43"
def git(*args): return subprocess.check_output(["git",*args],cwd=ROOT,text=True)
prefix="app/src/main/java/app/wensarafet/tracker/"
allowed={prefix+n+".java" for n in ("MainActivity","FinanceDbHelper","UndoJournal","CaptureEngine","Ui","WenScreenVisualMotion","WenTouchRipple","NavigationVisualDecorator")}
changed=set(git("diff","--name-only",BASE,"--","app/src/main","glass-engine").splitlines())
assert changed<=allowed,changed-allowed
assert (ROOT/"app/build.gradle").read_text()==git("show",BASE+":app/build.gradle").replace('versionCode 33','versionCode 34').replace('versionName "2.2.7"','versionName "2.2.8"')
assert "android.permission.INTERNET" not in (ROOT/"app/src/main/AndroidManifest.xml").read_text()
print("2.2.8 scope PASS: security, license, USSD and other runtime files unchanged")
