# Bouncy Castle hybrid TLS proof and Android 14 probe

Not part of the MycNotes APK. It enables no setting, performs no real backup,
and talks only to a local fixture using a fake Authorization header.

## What is verified

On a JDK 17 host, Bouncy Castle JSSE 1.84 uses one explicitly constructed
`SSLContext` per connection, a single allowed TLS 1.3 group
(`X25519MLKEM768`, IANA `0x11ec`), HTTPS endpoint identification, and a
separately supplied trust-manager factory. It never modifies the process-wide
JCA providers or TLS settings. The OpenSSL server independently reports the
actual negotiated group and whether it resumed a session.

The test passes on a trusted hybrid endpoint (server received 26 fixture bytes,
not resumed) and blocks a classical-only endpoint, hostname mismatch, and
untrusted certificate (each received zero application bytes). This is proof
for the pinned provider/control flow, not a claim about an unknown platform
provider or just a TLS/cipher version. The provider only accepts a key share
from its offered agreements, and no previous session, PSK, early data, or
automatic fallback is supplied by the client. The public BCJSSE API does not
return an exact negotiated group; the one-group constraint is the client's
proof and the test server checks it independently.

## Reproduce the host proof

Prerequisites: JDK 17, OpenSSL 3.5+, Python 3, a C compiler, pkg-config.
Download only the exact Maven Central artifacts listed below. The scripts
verify their SHA-256 digests before loading them:

- `org.bouncycastle:bcprov-jdk18on:1.84` as `bcprov.jar`
- `org.bouncycastle:bctls-jdk18on:1.84` as `bctls.jar`
- `org.bouncycastle:bcutil-jdk18on:1.84` as `bcutil.jar`

Run `./check-host.sh /absolute/path/to/artifacts` from this directory.

## Real Android 14 run

The small standalone fixture APK builds with Android platform 36 and build
tools 35 or 36. Its target SDK is 34 and its ID is
`com.c1ylco.mycnotes.pqtprobe`, separate from MycNotes. The device probe uses
Android's default `TrustManagerFactory`, not the host's injected test keystore.
A regenerated positive-test CA is trusted only in the disposable fixture APK's
debug override, with pin override disabled. The negative certificate is never
added. No production trust config is edited.

On a branch-only CI job or on a local disposable emulator:

1. Use a Linux GitHub-hosted runner with KVM and JDK 17. Set up Android SDK
   (`platform-tools`, platform 36, build tools 36, Android 14 x86_64 system
   image), and boot the emulator. The normal project Android CI job installs
   the SDK but does not run a real emulator.
2. Supply the pinned jars as above, and use OpenSSL 3.5+ for the fixture server.
3. Run `python3 verify-android.py /absolute/path/to/artifacts emulator-5554`.
   The script requires Android API 34 and a serial beginning with
   `emulator-`, uses ephemeral test certificates and `adb reverse` to
   loopback servers, checks all four cases, and removes the fixture APK after
   the run. Do not point it at an actual phone or publish this APK.

## Integration blockers and footprint

- Host proof and standalone Android APK assembly/signature verification passed
  locally. An Android 14 emulator is unavailable in this environment, so the
  Android probe's handshake and platform trust behavior are not yet verified.
- The existing app already uses BC provider 1.84. Extra Maven artifacts are
  TLS and shared utility (roughly 2.10 MiB combined JAR download, not a
  measured shipped-app delta); this standalone test APK includes the provider
  and both extra artifacts and is about 2.1 MiB. Measure release APK with R8
  before offering this option. The Java route needs no new Android NDK ABIs.
- Keep an eventual strict backup client separate from the normal client,
  with the actual guarded connection carrying every request. Keep the
  existing Android trust, authorized destination checks, no redirects,
  cancellation, and streaming. Disable implicit retry/fallback, early data,
  shared connection pooling, cross-host reuse, and PSK/session resume for the
  guarded mode. Test the actual OkHttp integration and both S3 and WebDAV
  credentials via fake endpoints after the platform probe passes. This
  fixture intentionally doesn't change app request or backup code.
- Prefer-with-fallback cannot reuse the one-group proof if the provider offers
  several groups and exposes no exact result. A failed strict attempt by
  itself is not evidence that a server lacks the hybrid group, nor a reason
  to ignore hostname/trust errors. No fallback is implemented here. Keep the
  current standard HTTPS mode until verification; do not market or display
  a successful hybrid status from TLS 1.3 alone.

Primary sources: [RFC 10024](https://www.rfc-editor.org/rfc/rfc10024.html),
[BCJSSE 1.84 parameters](https://github.com/bcgit/bc-java/blob/r1rv84/tls/src/main/java/org/bouncycastle/jsse/BCSSLParameters.java),
[BC TLS 1.84 handshake](https://github.com/bcgit/bc-java/blob/r1rv84/tls/src/main/java/org/bouncycastle/tls/TlsClientProtocol.java),
[Android trust debug overrides](https://developer.android.com/privacy-and-security/security-config#TrustingDebugCa),
[OpenSSL group API](https://docs.openssl.org/3.5/man3/SSL_get0_group_name/).
