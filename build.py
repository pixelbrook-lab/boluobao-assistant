import hashlib
import os
import re
import shutil
import subprocess
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
APK_SRC = ROOT / "apk-src"
BUILD = ROOT / "build"
DIST = ROOT / "dist"
LIBS = ROOT / "libs"

JDK_BIN = Path(os.environ.get("JDK_BIN", r"D:\Grok\android-dev\jdk21\bin"))
BUILD_TOOLS = Path(os.environ.get("ANDROID_BUILD_TOOLS", r"D:\Grok\android-dev\sdk\build-tools\36.0.0"))
ANDROID_JAR = Path(os.environ.get("ANDROID_JAR", r"D:\Grok\android-dev\sdk\platforms\android-36\android.jar"))

JAVAC = str(JDK_BIN / "javac.exe")
KEYTOOL = str(JDK_BIN / "keytool.exe")
AAPT2 = str(BUILD_TOOLS / "aapt2.exe")
D8 = str(BUILD_TOOLS / "d8.bat")
ZIPALIGN = str(BUILD_TOOLS / "zipalign.exe")
APKSIGNER = str(BUILD_TOOLS / "apksigner.bat")

STORE_PASS = "blbhook"
KEY_ALIAS = "blbhook"


def run(cmd):
    print(">>", " ".join(cmd))
    env = os.environ.copy()
    env["JAVA_HOME"] = str(JDK_BIN.parent)
    env["PATH"] = str(JDK_BIN) + os.pathsep + env.get("PATH", "")
    subprocess.check_call(cmd, env=env)


def parse_version_info():
    manifest = (APK_SRC / "AndroidManifest.xml").read_text(encoding="utf-8")
    vc = re.search(r'android:versionCode="(\d+)"', manifest).group(1)
    vn = re.search(r'android:versionName="([^"]+)"', manifest).group(1)
    return vc, vn


def main():
    vc, vn = parse_version_info()

    if BUILD.exists():
        shutil.rmtree(BUILD)
    BUILD.mkdir(parents=True)
    if DIST.exists():
        shutil.rmtree(DIST)
    DIST.mkdir(parents=True, exist_ok=True)

    compiled_res = BUILD / "res_compiled.zip"
    run([AAPT2, "compile", "--dir", str(APK_SRC / "res"), "-o", str(compiled_res)])

    unsigned_res_apk = BUILD / "base_res.apk"
    run([
        AAPT2, "link",
        "-I", str(ANDROID_JAR),
        "--manifest", str(APK_SRC / "AndroidManifest.xml"),
        "--java", str(BUILD / "gen"),
        "-o", str(unsigned_res_apk),
        str(compiled_res),
    ])

    classes_dir = BUILD / "classes"
    classes_dir.mkdir(parents=True)
    java_files = [str(p) for p in (APK_SRC / "java").rglob("*.java")] + [
        str(p) for p in (BUILD / "gen").rglob("*.java")
    ]
    cp = os.pathsep.join([
        str(ANDROID_JAR),
        str(LIBS / "libxposed-api-102.jar"),
        str(LIBS / "libxposed-interface-102.jar"),
    ])
    run([
        JAVAC,
        "-encoding", "UTF-8",
        "--release", "11",
        "-cp", cp,
        "-d", str(classes_dir),
    ] + java_files)

    dex_out = BUILD / "dex"
    dex_out.mkdir(parents=True)
    classes_jar = BUILD / "classes.jar"
    with zipfile.ZipFile(classes_jar, "w", compression=zipfile.ZIP_STORED) as z:
        for p in sorted(classes_dir.rglob("*.class")):
            z.write(p, p.relative_to(classes_dir).as_posix())
    run([
        D8,
        "--min-api", "26",
        "--lib", str(ANDROID_JAR),
        "--classpath", str(LIBS / "libxposed-api-102.jar"),
        "--classpath", str(LIBS / "libxposed-interface-102.jar"),
        "--output", str(dex_out),
        str(classes_jar),
    ])

    unaligned_apk = BUILD / "unaligned.apk"
    shutil.copy2(unsigned_res_apk, unaligned_apk)
    with zipfile.ZipFile(unaligned_apk, "a", compression=zipfile.ZIP_DEFLATED) as z:
        z.write(dex_out / "classes.dex", "classes.dex")
        xposed_root = APK_SRC / "xposed"
        for f in sorted(xposed_root.rglob("*")):
            if f.is_file():
                rel = f.relative_to(xposed_root).as_posix()
                content = f.read_bytes().replace(b"\r\n", b"\n")
                z.writestr(rel, content)

    aligned_apk = BUILD / "aligned.apk"
    run([ZIPALIGN, "-f", "-p", "4", str(unaligned_apk), str(aligned_apk)])

    keystore = ROOT / "keystore.jks"
    if not keystore.exists():
        run([
            KEYTOOL, "-genkeypair", "-v",
            "-keystore", str(keystore),
            "-storepass", STORE_PASS,
            "-keypass", STORE_PASS,
            "-alias", KEY_ALIAS,
            "-keyalg", "RSA", "-keysize", "2048",
            "-validity", "10000",
            "-dname", "CN=BLBHook,O=Local,C=CN",
        ])

    signed_apk = DIST / f"blbhook-v{vn}.apk"
    run([
        APKSIGNER, "sign",
        "--ks", str(keystore),
        "--ks-key-alias", KEY_ALIAS,
        "--ks-pass", "pass:" + STORE_PASS,
        "--key-pass", "pass:" + STORE_PASS,
        "--out", str(signed_apk),
        str(aligned_apk),
    ])
    run([APKSIGNER, "verify", "-v", str(signed_apk)])

    digest = hashlib.sha256(signed_apk.read_bytes()).hexdigest()
    print("\n=== BLBHOOK BUILD SUCCESS ===")
    print("APK:", signed_apk)
    print("Size:", signed_apk.stat().st_size, "bytes")
    print("SHA256:", digest)
    print("versionCode:", vc, "versionName:", vn)


if __name__ == "__main__":
    main()
