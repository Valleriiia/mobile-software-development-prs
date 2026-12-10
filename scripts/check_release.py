#!/usr/bin/env python3
"""Перевіряє зібрані release-артефакти: підпис, розмір, наявність mapping.txt.

Запуск після `gradle assembleRelease bundleRelease`:

    python scripts/check_release.py [корінь проєкту] [--expect-sha256 AB:CD:...]

APK перевіряється через apksigner (Android SDK build-tools), AAB через keytool (JDK).
--expect-sha256 — відбиток сертифіката з `keytool -list -v -keystore ...`: збірка вважається
правильною, лише якщо підписана саме цим ключем. Код завершення 1 при будь-якій проблемі.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

EXE_SUFFIX = ".bat" if os.name == "nt" else ""


def sdk_directory(root: Path):
    for variable in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        value = os.environ.get(variable)
        if value:
            return Path(value)
    properties = root / "local.properties"
    if properties.is_file():
        for line in properties.read_text(encoding="utf-8").splitlines():
            if line.startswith("sdk.dir="):
                # У local.properties на Windows слеші екрановані: C\:\\Users\\...
                return Path(line.split("=", 1)[1].replace("\\:", ":").replace("\\\\", "\\"))
    return None


def find_apksigner(root: Path):
    on_path = shutil.which("apksigner")
    if on_path:
        return on_path
    sdk = sdk_directory(root)
    if sdk is None or not (sdk / "build-tools").is_dir():
        return None
    versions = sorted((p for p in (sdk / "build-tools").iterdir() if p.is_dir()), key=lambda p: [
        int(x) if x.isdigit() else 0 for x in re.split(r"[.-]", p.name)
    ])
    for version in reversed(versions):
        candidate = version / f"apksigner{EXE_SUFFIX}"
        if candidate.is_file():
            return str(candidate)
    return None


def run(command):
    result = subprocess.run(command, capture_output=True, text=True, encoding="utf-8", errors="replace")
    return result.returncode, (result.stdout or "") + (result.stderr or "")


def megabytes(path: Path) -> str:
    return f"{path.stat().st_size / (1024 * 1024):.2f} МБ"


def fingerprint_from(output: str):
    match = re.search(r"SHA-?256(?: digest)?:\s*([0-9A-Fa-f:]{64,95})", output)
    if not match:
        return None
    raw = match.group(1).replace(":", "").upper()
    return ":".join(raw[i:i + 2] for i in range(0, len(raw), 2))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("root", nargs="?", default=".")
    parser.add_argument("--expect-sha256", default=None)
    args = parser.parse_args()
    root = Path(args.root)
    problems = []
    expected = args.expect_sha256.replace(":", "").upper() if args.expect_sha256 else None

    apks = sorted((root / "app/build/outputs/apk/release").glob("*.apk"))
    bundles = sorted((root / "app/build/outputs/bundle/release").glob("*.aab"))
    mapping = root / "app/build/outputs/mapping/release/mapping.txt"

    if not apks and not bundles:
        print("Release-артефактів немає: виконайте `gradle assembleRelease bundleRelease`.")
        return 1

    for apk in apks:
        print(f"APK: {apk.name} ({megabytes(apk)})")
        if "unsigned" in apk.name:
            problems.append(f"{apk.name} непідписаний: створіть keystore.properties (docs/RELEASE.md)")
            continue
        signer = find_apksigner(root)
        if signer is None:
            problems.append("apksigner не знайдено: задайте ANDROID_HOME або sdk.dir у local.properties")
            continue
        code, output = run([signer, "verify", "--print-certs", "-v", str(apk)])
        print("  " + output.strip().replace("\n", "\n  "))
        if code != 0:
            problems.append(f"apksigner відхилив {apk.name}")
            continue
        found = fingerprint_from(output)
        if expected and (found is None or found.replace(":", "") != expected):
            problems.append(f"відбиток підпису {apk.name} не збігається з очікуваним ({found})")

    for bundle in bundles:
        print(f"AAB: {bundle.name} ({megabytes(bundle)})")
        keytool = shutil.which("keytool")
        if keytool is None:
            problems.append("keytool не знайдено: додайте JDK до PATH")
            continue
        code, output = run([keytool, "-printcert", "-jarfile", str(bundle)])
        print("  " + output.strip().replace("\n", "\n  "))
        found = fingerprint_from(output)
        if code != 0 or found is None:
            problems.append(f"{bundle.name} не має підпису")
        elif expected and found.replace(":", "") != expected:
            problems.append(f"відбиток підпису {bundle.name} не збігається з очікуваним ({found})")

    if mapping.is_file():
        print(f"mapping.txt: {megabytes(mapping)} (збережіть разом із цією версією для розшифрування стеків)")
    else:
        problems.append("mapping.txt немає: R8 вимкнено чи збірка не release")

    print()
    if problems:
        print("ПРОБЛЕМИ:")
        for problem in problems:
            print(f" - {problem}")
        return 1
    print("Release-збірка в порядку.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
