#!/usr/bin/env python3
"""Run the standalone test APK on an explicitly selected Android 14 emulator."""
from pathlib import Path
from subprocess import PIPE, Popen, run
from tempfile import TemporaryDirectory
import sys

jars, serial = sys.argv[1:]
if not serial.startswith("emulator-"):
    raise SystemExit("Only a disposable Android 14 emulator may run this fixture")
adb = ["adb", "-s", serial]
package = "com.c1ylco.mycnotes.pqtprobe"
sdk = run(adb + ["shell", "getprop", "ro.build.version.sdk"], check=True,
          capture_output=True, text=True).stdout.strip()
if sdk != "34":
    raise SystemExit(f"Android 14 emulator required; found API {sdk}")

with TemporaryDirectory() as name:
    root = Path(name)
    for fixture in ("trusted", "untrusted"):
        run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "1",
             "-subj", "/CN=backup.test", "-addext", "subjectAltName=DNS:backup.test",
             "-keyout", str(root / f"{fixture}.key"), "-out", str(root / f"{fixture}.crt")],
            check=True, capture_output=True)
    apk = root / "mycnotes-pqt-fixture.apk"
    run(["sh", "./build-android-probe.sh", jars, str(root / "trusted.crt"), str(apk)], check=True)
    run(["cc", "-Wall", "-Wextra", "-Werror", "host-server.c", "-o", str(root / "server"),
         "-lssl", "-lcrypto"], check=True)
    run(adb + ["install", "-t", str(apk)], check=True, timeout=30)
    try:
        for group, hostname, fixture, expected in [
            ("X25519MLKEM768", "backup.test", "trusted", True),
            ("X25519", "backup.test", "trusted", False),
            ("X25519MLKEM768", "wrong.test", "trusted", False),
            ("X25519MLKEM768", "backup.test", "untrusted", False),
        ]:
            with Popen([str(root / "server"), str(root / f"{fixture}.crt"),
                        str(root / f"{fixture}.key"), group],
                       stdout=PIPE, stderr=PIPE, text=True) as server:
                try:
                    port = server.stdout.readline().strip()
                    assert port.isdecimal(), port
                    forward = f"tcp:{port}"
                    run(adb + ["reverse", forward, forward], check=True)
                    try:
                        client = run(adb + ["shell", "am", "instrument", "-w",
                            "-e", "hostname", hostname, "-e", "port", port,
                            "-e", "permit", str(expected).lower(),
                            f"{package}/.ProbeInstrumentation"],
                            check=True, timeout=25, capture_output=True, text=True)
                        assert "MYCNOTES_PQT_PROBE_OK" in client.stdout, client.stdout + client.stderr
                        out, err = server.communicate(timeout=6)
                        assert server.returncode == 0, (out, err)
                        exact = ("group=X25519MLKEM768 resumed=0 application_bytes=26"
                                 if expected else "application_bytes=0")
                        assert exact in out, (exact, out)
                        print(f"{hostname} / {group} / {fixture}: {out.strip()}")
                    finally:
                        run(adb + ["reverse", "--remove", forward], check=False)
                finally:
                    if server.poll() is None:
                        server.kill()
    finally:
        run(adb + ["uninstall", package], check=False)
