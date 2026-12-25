#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
ROOT=$(cd .. && pwd)
: "${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK with build-tools 35.0.0 and android-35}"
bt="${BUILD_TOOLS_DIR:-$ANDROID_HOME/build-tools/35.0.0}"
jar="$ANDROID_HOME/platforms/android-35/android.jar"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
mkdir -p "$out/classes" "$out/lib/arm64-v8a"
cp "$ROOT/android/"lib{vaultblood,familyindex}.so "$out/lib/arm64-v8a/"
"$bt/aapt2" compile --dir res -o "$out/res.zip"
"$bt/aapt2" link -I "$jar" --manifest AndroidManifest.xml -o "$out/raw.apk" "$out/res.zip"
if command -v javac >/dev/null; then compiler=javac; else compiler="java -m jdk.compiler/com.sun.tools.javac.Main"; fi
$compiler -source 8 -target 8 -bootclasspath "$jar:$bt/core-lambda-stubs.jar" -d "$out/classes" src/*.java
"$bt/d8" --lib "$jar" --min-api 30 --output "$out" "$out/classes"/local/family/vault/*.class
(cd "$out"; zip -q raw.apk classes.dex; zip -q -0 raw.apk lib/arm64-v8a/*.so)
"$bt/zipalign" -P 16 -f 4 "$out/raw.apk" "$out/aligned.apk"
# Never generate a replacement signer. Default is an unsigned aligned compile proof,
# not an installable update. New stable Next package requires owner-controlled durable signer; never auto-generate.
"$bt/zipalign" -P 16 -c 4 "$out/aligned.apk"
"$bt/aapt2" dump badging "$out/aligned.apk" | grep -E 'package:|sdkVersion|targetSdkVersion|application-label|native-code'
if [[ "${SIGN_UPDATE:-0}" != "1" ]]; then
    cp "$out/aligned.apk" FamilyVaultNext-UNSIGNED.apk
    echo "Unsigned compile proof only; NOT an installable update."
    exit 0
fi
: "${SIGN_KEYSTORE:?Owner-persisted Next signing keystore required}"
: "${SIGN_STOREPASS_FILE:?Owner-persisted Next signing password file required}"
: "${SIGN_EXPECTED_CERT_SHA256:?Expected Next certificate SHA-256 required}"
expected="$SIGN_EXPECTED_CERT_SHA256"
[[ "$expected" =~ ^[0-9a-f]{64}$ ]] || { echo "Invalid expected certificate digest"; exit 1; }
"$bt/apksigner" sign --ks "$SIGN_KEYSTORE" --ks-pass "file:$SIGN_STOREPASS_FILE" --out "$out/signed.apk" "$out/aligned.apk"
"$bt/apksigner" verify --verbose --print-certs "$out/signed.apk" >"$out/signature.txt"
actual=$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' "$out/signature.txt")
[[ "$actual" == "$expected" && $(grep -c '^Signer #[0-9]* certificate SHA-256 digest:' "$out/signature.txt") == 1 ]] || { echo "Wrong Next signer: refusing release"; exit 1; }
"$bt/zipalign" -P 16 -c 4 "$out/signed.apk"
cp "$out/signed.apk" FamilyVaultNext.apk
cat "$out/signature.txt"
