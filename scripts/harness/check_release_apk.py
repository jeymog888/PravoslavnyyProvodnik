"""Read-only checks on a signed universal APK for Feoria's existing GitHub channel.

Supply a trusted SHA-256 for the final APK, distinct from the unsigned CI artifact.
To compare the payload with CI, pass --unsigned app-release-unsigned.apk and
--unsigned-sha256 with the digest from the verified release artifact's SHA256SUMS.
For a control run against the public 1.2.0 build, pass --version 1.2.0 --code 17.
No installation, signing, network requests or app-store eligibility assessment.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys
import zipfile


# Preserve upgrade compatibility with the GitHub build documented in VERIFICATION-1.2.0.md.
# Its legacy debug certificate does not imply the package is debuggable.
CERT = "bb0ea3162b2129b7411ed3a15956c6f2065c685574c1caa24fb260e452ef5247"
PKG = "ru.liturgyguide"
PERMS = {
    "android.permission.INTERNET", "android.permission.RECORD_AUDIO",
    "android.permission.ACCESS_COARSE_LOCATION", "android.permission.ACCESS_FINE_LOCATION",
    PKG + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
}
# EI_CLASS and e_machine in the ELF header.
ABIS = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40), "x86_64": (2, 62), "x86": (1, 3)}
LIBS = {"libandroidx.graphics.path.so", "libtesseract.so", "libjpeg.so", "libleptonica.so", "libpngx.so"}
# Data files verified against both build 17 and current sources. Re-review on catalog/model change.
ASSETS = {
    "assets/discovery/churches-ru.json": "3002f107dc408eec1fcebd31d53d9373b9ac5af6f1fcaf5094d35615e9abc31d",
    "assets/discovery/places-ru.json": "744c2a01cdc6899ddf5b2ce56792314b7090e1e02770949b3da672decc92ca1e",
    "assets/ocr/rus.traineddata": "e16e5e036cce1d9ec2b00063cf8b54472625b9e14d893a169e2b0dedeb4df225",
}


def require(ok, message):
    if not ok:
        raise ValueError(message)


def stream_sha(stream):
    digest = hashlib.sha256()
    for chunk in iter(lambda: stream.read(1024 * 1024), b""):
        digest.update(chunk)
    return digest.hexdigest()


def sha(path):
    with path.open("rb") as stream:
        return stream_sha(stream)


def zip_payload(path):
    # APK v2 signatures are outside the ZIP entries. Compare every entry, including
    # META-INF, independently of archive ordering, alignment padding and timestamps.
    entries = {}
    with zipfile.ZipFile(path) as archive:
        for item in archive.infolist():
            require(item.orig_filename == item.filename and item.filename not in entries,
                    "Duplicate or ambiguous ZIP entry: " + item.filename)
            with archive.open(item) as stream:
                entries[item.filename] = (item.compress_type, stream_sha(stream))
    return entries


def check_unsigned(signed, unsigned, expected_sha256):
    unsigned = unsigned.resolve(strict=True)
    require(unsigned.is_file(), "Unsigned APK file required")
    require(not signed.samefile(unsigned), "Signed and unsigned APK must be different files")
    digest = sha(unsigned)
    require(digest == expected_sha256.lower(), "Unsigned APK SHA-256 mismatch")
    require(digest != sha(signed), "Unsigned APK is a copy of the signed APK")
    original = zip_payload(unsigned)
    final = zip_payload(signed)
    require(original and original.keys() == final.keys(), "APK entry names differ")
    for name, entry in original.items():
        require(entry == final[name], "APK compression method or content differs: " + name)
    require(sha(unsigned) == digest, "Unsigned APK changed during inspection")
    return {"unsigned_sha256": digest, "matching_entries": len(original)}


def run(*args):
    env = {"PATH": os.defpath, "LANG": "C", "LC_ALL": "C"}
    if os.name == "nt":
        env["SystemRoot"] = os.environ["SystemRoot"]
    result = subprocess.run(args, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=60, env=env)
    require(result.returncode == 0, f"{Path(args[0]).name} exited with code {result.returncode}")
    return result.stdout.decode("utf-8").replace("\r\n", "\n")


def tools(kit):
    """Prefer an explicit kit, then the platform SDK, then the local macOS kit."""
    suffix = ".exe" if os.name == "nt" else ""
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not kit and not sdk:
        kit = Path(__file__).resolve().parents[2] / ".local/toolchain"
        require((kit / "sdk").is_dir(), "Set ANDROID_HOME or ANDROID_SDK_ROOT, or pass --toolchain")
    directory = (kit / "sdk" if kit else Path(sdk)).resolve() / "build-tools"
    require(directory.is_dir(), "Missing Android SDK build-tools")
    stable = [p for p in directory.iterdir() if re.fullmatch(r"\d+\.\d+\.\d+", p.name)
              and (p / ("aapt" + suffix)).is_file() and (p / "lib/apksigner.jar").is_file()]
    require(stable, "Install Android SDK Build Tools with aapt and apksigner.jar")
    bt = max(stable, key=lambda p: (p.name == "34.0.0", tuple(map(int, p.name.split(".")))))
    home = os.environ.get("JAVA_HOME")
    if kit and not home:
        home = next((p for p in sorted(kit.glob("jdk-17*/Contents/Home")) if (p / "bin/java").is_file()), None)
    java = Path(home) / "bin" / ("java" + suffix) if home else shutil.which("java")
    require(java and Path(java).is_file(), "Set JAVA_HOME to a JDK 17+ installation")
    version = run(java, "--version").splitlines()[0]
    major = re.search(r"\b(\d+)(?:\.|\s|$)", version)
    require(major and int(major[1]) >= 17, "Requires Java 17 or newer")
    return bt / ("aapt" + suffix), bt / "lib/apksigner.jar", java, version


def only(pattern, source):
    matches = re.findall(pattern, source, re.M)
    require(len(matches) == 1, "Expected one field: " + pattern)
    return matches[0]


def check_signature(signature, out):
    out["signers"] = int(only(r"^Number of signers: (\d+)$", signature))
    out["cert_sha256"] = only(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$", signature).lower()
    out["schemes"] = re.findall(r"^Verified using (v[\d.]+) scheme .*: true$", signature, re.M)
    require(out["signers"] == 1 and out["cert_sha256"] == CERT, "Unexpected APK signer")
    require("v2" in out["schemes"], "No v2 coverage for Android 8")


def check_manifest(badge, xml, expected_version, expected_code, out):
    pkg, code, version = only(r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badge)
    label = only(r"^application-label:'([^']*)'$", badge)
    launch = only(r"^launchable-activity: name='([^']+)' +label='([^']*)'", badge)
    sdk = [int(only(r"^" + key + r":'([0-9]+)'$", badge)) for key in ("sdkVersion", "targetSdkVersion")]
    out.update(package=pkg, version_name=version, version_code=int(code), label=label, launcher=launch, min_target_sdk=sdk)
    require((pkg, code, version, label) == (PKG, str(expected_code), expected_version, "Феория"),
            "Package/version/label mismatch")
    require(launch == (PKG + ".ui.MainActivity", label) and sdk == [26, 35], "Unexpected launcher/SDK")
    require('name(0x01010003)="ru.liturgyguide.LiturgyGuideApplication"' in xml, "Application class mismatch")
    for flag in ("debuggable", "testOnly", "allowBackup"):
        attrs = re.findall(r"^\s*A: android:" + flag + r"\([^)]*\)=(.*)$", xml, re.M)
        # Missing backup flag permits backup. Missing debug/test flags default to false.
        out[flag] = attrs != ["(type 0x12)0x0"] if attrs else flag == "allowBackup"
        require(not out[flag], flag + " enabled or ambiguous")
    variants = r"E: (?:instrumentation|uses-split)\b|A: split=|ru\.liturgyguide\.(?:test|preview|debug)\b"
    require("application-debuggable" not in badge and not re.search(variants, xml),
            "Unexpected debug/test/split/preview variant")
    perms = re.findall(r"^uses-permission[^:]*: name='([^']+)'", badge, re.M)
    out["permissions"] = sorted(perms)
    require(set(perms) == PERMS and len(perms) == len(PERMS) == len(re.findall(r"E: uses-permission\b", xml)),
            "Unexpected requested permissions")


def native(archive, stream, name, abi):
    info = archive.getinfo(name)
    stream.seek(info.header_offset)
    header = stream.read(30)
    require(header[:4] == b"PK\x03\x04" and info.compress_type == zipfile.ZIP_STORED,
            "Bad native ZIP storage: " + name)
    # Alignment applies to the actual payload, after the variable local name and extra fields.
    offset = info.header_offset + 30 + sum(struct.unpack_from("<HH", header, 26))
    require(offset % 16384 == 0, "ZIP alignment: " + name)
    data = archive.read(name)
    kind, machine = ABIS[abi]
    require(data[:6] == b"\x7fELF" + bytes((kind, 1)) and struct.unpack_from("<HH", data, 16) == (3, machine),
            "Wrong shared library format: " + name)
    wide = kind == 2
    table = struct.unpack_from("<Q" if wide else "<I", data, 32 if wide else 28)[0]
    size, count = struct.unpack_from("<HH", data, 54 if wide else 42)
    require(size == (56 if wide else 32) and 0 < table < len(data) and table + count * size <= len(data),
            "Invalid ELF: " + name)
    aligns = []
    floor = 16384 if wide else 4096
    for i in range(count):
        fields = struct.unpack_from("<II6Q" if wide else "<8I", data, table + i * size)
        if fields[0] != 1:  # PT_LOAD
            continue
        start, virtual = fields[2:4] if wide else fields[1:3]
        align = fields[-1]
        require(align >= floor and align & (align - 1) == 0 and (virtual - start) % align == 0,
                "LOAD alignment: " + name)
        aligns.append(align)
    require(aligns, "Missing LOAD segments: " + name)
    return dict(zip_offset=offset, min_load_alignment=min(aligns), loads=len(aligns))


def check_archive(path, out):
    with path.open("rb") as stream, zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        require(len(names) == len(set(names)) and "classes.dex" in names and archive.testzip() is None,
                "Duplicate or corrupt ZIP / no dex")
        out["assets"] = {f: hashlib.sha256(archive.read(f)).hexdigest() for f in ASSETS}
        require(out["assets"] == ASSETS, "Catalog or OCR differs from approved content")
        found = {n for n in names if n.endswith(".so")}
        require(found == {f"lib/{abi}/{lib}" for abi in ABIS for lib in LIBS}, "Unexpected ABI/library set")
        out["native"] = {n: native(archive, stream, n, n.split("/")[1]) for n in sorted(found)}
        out["native_summary"] = dict(abis=sorted(ABIS), zip_16k_count=len(found), min_elf32_requirement=4096,
                                     elf64_16k_count=sum(ABIS[n.split("/")[1]][0] == 2 for n in found))


def audit(args, out):
    require((args.unsigned is None) == (args.unsigned_sha256 is None),
            "--unsigned and --unsigned-sha256 must be supplied together")
    path = args.apk.resolve(strict=True)
    require(path.is_file(), "APK file required")
    digest = sha(path)
    out.update(apk=path.name, bytes=path.stat().st_size, sha256=digest, expected_sha256=args.sha256.lower())
    require(digest == args.sha256.lower(), "SHA-256 mismatch")
    aapt, signer, java, jdk = tools(args.toolchain)
    out.update(build_tools=aapt.parent.name, java=jdk)
    signature = run(java, "-Dfile.encoding=UTF-8", "-jar", signer, "verify", "--verbose", "--print-certs", path)
    check_signature(signature, out)
    badge = run(aapt, "dump", "badging", path)
    xml = run(aapt, "dump", "xmltree", path, "AndroidManifest.xml")
    check_manifest(badge, xml, args.version, args.code, out)
    check_archive(path, out)
    if args.unsigned is not None:
        out.update(check_unsigned(path, args.unsigned, args.unsigned_sha256))
    require(sha(path) == digest, "APK changed during inspection")
    out["status"] = "PASS"


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--sha256", required=True)
    parser.add_argument("--unsigned", type=Path, help="Original unsigned APK from CI")
    parser.add_argument("--unsigned-sha256", help="Trusted CI SHA-256 for --unsigned")
    parser.add_argument("--version", "--version-name", default="1.4.0")
    parser.add_argument("--code", "--version-code", type=int, default=21)
    parser.add_argument("--toolchain", type=Path, help="Local kit with sdk/ and optional macOS jdk-17*/Contents/Home")
    result = {"status": "FAIL"}
    try:
        audit(parser.parse_args(), result)
    except Exception as exc:
        result["error"] = str(exc) or type(exc).__name__
    print(json.dumps(result, ensure_ascii=False, indent=2))
    sys.exit(0 if result["status"] == "PASS" else 1)
