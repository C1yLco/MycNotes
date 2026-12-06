#!/bin/sh
# Produces a standalone, explicitly test-only Android APK. Does not touch app sources or Gradle.
set -eu
if [ "$#" -ne 3 ]; then
    echo "usage: $0 <verified 1.84 jars directory> <fixture CA PEM> <probe.apk>" >&2
    exit 2
fi
jars="$(CDPATH= cd -- "$1" && pwd)"
anchor="$(realpath "$2")"
output="$(realpath -m "$3")"
cd "$(dirname "$0")"
sh verify-dependencies.sh "$jars"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Android SDK required}}"
tools="$sdk/build-tools/${ANDROID_BUILD_TOOLS_VERSION:-36.0.0}"
platform="$sdk/platforms/android-${ANDROID_COMPILE_API:-36}/android.jar"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT HUP INT TERM
mkdir -p "$tmp/classes" "$tmp/dex" "$tmp/res/raw" "$tmp/res/xml"
cp android-res/xml/probe_trust.xml "$tmp/res/xml/"
cp "$anchor" "$tmp/res/raw/fixture_anchor.pem"
javac -source 8 -target 8 -bootclasspath "$platform" -classpath "$jars/*" \
  -d "$tmp/classes" BcHybridHandshake.java ProbeInstrumentation.java
jar cf "$tmp/probe.jar" -C "$tmp/classes" .
"$tools/d8" --release --min-api 24 --lib "$platform" --output "$tmp/dex" \
  "$tmp/probe.jar" "$jars/bcprov.jar" "$jars/bctls.jar" "$jars/bcutil.jar"
"$tools/aapt2" compile --dir "$tmp/res" -o "$tmp/resources.zip"
"$tools/aapt2" link -I "$platform" --manifest AndroidManifest.xml \
  -o "$tmp/unsigned.apk" "$tmp/resources.zip"
zip -qj "$tmp/unsigned.apk" "$tmp/dex/"*.dex
"$tools/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
keytool -genkeypair -keyalg RSA -keysize 2048 -validity 2 -alias fixture \
  -dname "CN=Local MycNotes PQT Test" -keystore "$tmp/fixture.p12" \
  -storepass temporary-fixture-password -keypass temporary-fixture-password >/dev/null 2>&1
"$tools/apksigner" sign --ks "$tmp/fixture.p12" --ks-pass pass:temporary-fixture-password \
  --out "$output" "$tmp/aligned.apk"
"$tools/apksigner" verify "$output"
