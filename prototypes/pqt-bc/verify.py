#!/usr/bin/env python3
"""Run the isolated Java gate against real OpenSSL TLS 1.3, entirely on localhost."""
from pathlib import Path
from subprocess import PIPE, Popen, run
from tempfile import TemporaryDirectory
import sys

java, classpath, native_server = sys.argv[1:]
with TemporaryDirectory() as name:
    root = Path(name)
    for host in ("backup.test", "untrusted.test"):
        run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "1",
             "-subj", f"/CN={host}", "-addext", f"subjectAltName=DNS:{host}",
             "-keyout", str(root / f"{host}.key"), "-out", str(root / f"{host}.crt")],
            check=True, capture_output=True)
    cert = root / "backup.test.crt"
    for group, name_as_seen, anchor, want_success in [
        ("X25519MLKEM768", "backup.test", cert, True),
        ("X25519", "backup.test", cert, False),
        ("X25519MLKEM768", "wrong.test", cert, False),
        ("X25519MLKEM768", "backup.test", root / "untrusted.test.crt", False),
    ]:
        with Popen([native_server, str(cert), str(root / "backup.test.key"), group],
                   stdout=PIPE, stderr=PIPE, text=True) as server:
            try:
                port = server.stdout.readline().strip()
                assert port.isdecimal(), port
                run([java, "-cp", classpath, "com.c1ylco.mycnotes.pqtprobe.HostClient", str(anchor), name_as_seen, port,
                              str(want_success).lower()], check=True, text=True)
                out, err = server.communicate(timeout=4)
                assert server.returncode == 0, (out, err)
                expected_wire = "group=X25519MLKEM768 resumed=0 application_bytes=26" if want_success else "application_bytes=0"
                assert expected_wire in out, (expected_wire, out, err)
                print(f"{name_as_seen} / {group} / trust {anchor.stem}: {out.strip()}")
            finally:
                if server.poll() is None:
                    server.kill()
