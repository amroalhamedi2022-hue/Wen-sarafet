#!/usr/bin/env python3
"""Exercise release/upgrade safety gates with isolated fake SDK tools; no signing secrets."""
import os
import subprocess
import tempfile
from pathlib import Path

root = Path(__file__).resolve().parents[1]
builder = root / "scripts/build_apk.sh"
checker = root / "scripts/verify_upgrade_apk.sh"
source = builder.read_text(encoding="utf-8")
assert '--version-code "$APP_VERSION_CODE"' in source
assert '--version-name "$APP_VERSION_NAME"' in source
assert 'Wen-Sarafet-${APP_VERSION_NAME}-UNSIGNED.apk' in source
assert '--version-code 16' not in source
assert 'Wen-Sarafet-1.8.0.apk' not in source
assert 'EXPECTED_CERT_SHA256=' in source
assert '"$SIGNING_KEY_ALIAS"' in source
section = source.split('GRADLE_CONFIG="$PROJECT_DIR/app/build.gradle"', 1)[1].split('rm -rf "$BUILD_DIR"', 1)[0]
command = ('set -euo pipefail\nPROJECT_DIR="$1"\n'
           'GRADLE_CONFIG="$PROJECT_DIR/app/build.gradle"\n' + section
           + '\nprintf "%s|%s" "$APP_VERSION_CODE" "$APP_VERSION_NAME"\n')
parsed = subprocess.run(["bash", "-c", command, "bash", str(root)],
                        capture_output=True, text=True, check=True)
assert parsed.stdout == "41|2.3.5", parsed

cert = "6b8268e5b647b12a2aa055d7a22f7b8ea888e40fb863e74409938aad4ec789c9"
with tempfile.TemporaryDirectory() as directory:
    home = Path(directory)
    sdk_tools = home / "build-tools/35.0.0"
    sdk_tools.mkdir(parents=True)
    signer = sdk_tools / "apksigner"
    signer.write_text("""#!/bin/sh
for last do :; done
case "$last" in
  *wrong-cert*) digest=ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff ;;
  *) digest=6b8268e5b647b12a2aa055d7a22f7b8ea888e40fb863e74409938aad4ec789c9 ;;
esac
echo "Signer #1 certificate SHA-256 digest: $digest"
""")
    aapt = sdk_tools / "aapt"
    aapt.write_text("""#!/bin/sh
case "$2" in
  badging)
    case "$3" in
      *wrong-package*) pkg=unrelated.app ;;
      *) pkg=app.wensarafet.tracker ;;
    esac
    case "$3" in
      *original*|*same-version*) code=16 ;;
      *current-1810*) code=26 ;;
      *current-181*) code=17 ;;
      *current-182*) code=18 ;;
      *current-183*) code=19 ;;
      *current-184*) code=20 ;;
      *current-185*) code=21 ;;
      *current-187*) code=23 ;;
      *same-as-current*) code=23 ;;
      *current-188*) code=24 ;;
      *current-189*) code=25 ;;
      *current-190*) code=27 ;;
      *current-200*) code=28 ;;
      *current-210*) code=29 ;;
      *current-220*) code=30 ;;
      *current-228*) code=34 ;;
      *current-229*) code=35 ;;
      *current-230*) code=36 ;;
      *current-231*) code=37 ;;
      *current-232*) code=38 ;;
      *current-233*) code=39 ;;
      *current-234*) code=40 ;;
      *) code=41 ;;
    esac
    echo "package: name='$pkg' versionCode='$code' versionName='2.3.5'"
    ;;
  xmltree)
    case "$3" in
      *debuggable*) echo "android:debuggable(0x0101000f)=(type 0x12)0xffffffff" ;;
    esac
    ;;
esac
""")
    for executable in (signer, aapt):
        executable.chmod(0o700)
    original = home / "original.apk"
    original.write_bytes(b"fake original")
    env = os.environ.copy()
    env["ANDROID_SDK_ROOT"] = str(home)
    env.pop("ANDROID_HOME", None)

    def run(name):
        apk = home / name
        apk.write_bytes(b"fake candidate")
        return subprocess.run(["bash", str(checker), str(original), str(apk)],
                              env=env, capture_output=True, text=True)

    good = run("candidate.apk")
    assert good.returncode == 0 and "PASS" in good.stdout, (good.stdout, good.stderr)
    previous = home / "current-187.apk"
    previous.write_bytes(b"fake signed 1.8.7")
    current_upgrade = subprocess.run(
        ["bash", str(checker), str(previous), str(home / "candidate.apk")],
        env=env, capture_output=True, text=True,
    )
    assert current_upgrade.returncode == 0 and "PASS" in current_upgrade.stdout, current_upgrade.stderr
    trusted188 = home / "current-188.apk"
    trusted188.write_bytes(b"fake owner original signed version 1.8.8")
    verified188 = subprocess.run(
        ["bash", str(checker), str(trusted188), str(home / "candidate.apk")],
        env=env, capture_output=True, text=True,
    )
    assert verified188.returncode == 0 and "24 -> 41" in verified188.stdout, (
        verified188.stdout, verified188.stderr
    )
    # Validate every newer original-signed predecessor without replacing the signer gate.
    for old_name, old_code in (("current-189.apk", 25),
                               ("current-1810.apk", 26),
                               ("current-190.apk", 27),
                               ("current-200.apk", 28),
                               ("current-210.apk", 29),
                               ("current-220.apk", 30), ("current-228.apk", 34), ("current-229.apk", 35), ("current-230.apk", 36), ("current-231.apk",37), ("current-232.apk",38), ("current-233.apk",39), ("current-234.apk",40)):
        prior = home / old_name
        prior.write_bytes(b"fake previously signed owner APK")
        verified = subprocess.run(
            ["bash", str(checker), str(prior), str(home / "candidate.apk")],
            env=env, capture_output=True, text=True,
        )
        assert verified.returncode == 0 and f"{old_code} -> 41" in verified.stdout, (
            old_name, verified.stdout, verified.stderr
        )
    stale = home / "same-as-current.apk"
    stale.write_bytes(b"old candidate")
    rejected = subprocess.run(
        ["bash", str(checker), str(previous), str(stale)],
        env=env, capture_output=True, text=True,
    )
    assert rejected.returncode != 0, "same-version patch mistakenly accepted"
    for name in ("wrong-cert.apk", "same-version.apk", "wrong-package.apk", "debuggable.apk"):
        rejected = run(name)
        assert rejected.returncode != 0, (name, rejected.stdout, rejected.stderr)

print("UpgradeGateContract: source version, same certificate, increased version, package and debug safety PASS")
