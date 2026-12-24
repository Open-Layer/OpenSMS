#!/usr/bin/env bash
# Tests sign-release.sh with keys that only exist while it runs. It needs the release APK and bundle.
set -euo pipefail

cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

apk=app/build/outputs/apk/release/app-release-unsigned.apk
bundle=app/build/outputs/bundle/release/app-release.aab

fail() {
    echo "error: $*" >&2
    exit 1
}

create_key() {
    keytool -genkeypair -storetype PKCS12 -keystore "$work/$1.p12" -alias opensms -keyalg RSA -keysize 4096 \
        -validity 1 -dname "CN=Test" -storepass:env SIGNING_KEYSTORE_PASSWORD 2>/dev/null
    keytool -exportcert -keystore "$work/$1.p12" -alias opensms -file "$work/$1.crt" \
        -storepass:env SIGNING_KEYSTORE_PASSWORD 2>/dev/null
}

digest() {
    shasum -a 256 "$work/$1.crt" | cut -c1-64
}

export SIGNING_KEYSTORE_PASSWORD="only for this test"
create_key first
create_key second
SIGNING_KEYSTORE_BASE64=$(base64 <"$work/first.p12")
export SIGNING_KEYSTORE_BASE64

SIGNING_CERTIFICATE_SHA256=$(digest first) scripts/sign-release.sh "$apk" "$bundle" "$work/signed"
(cd "$work/signed" && shasum -a 256 -c SHA256SUMS)

if SIGNING_CERTIFICATE_SHA256=$(digest second) scripts/sign-release.sh "$apk" "$bundle" "$work/other" 2>"$work/error"; then
    fail "it accepted a different key"
fi
grep -q 'this is not the key of OpenSMS' "$work/error" || fail "it failed for another reason: $(cat "$work/error")"
[[ -z $(ls "$work/other") ]] || fail "it left files signed with a different key"

echo "The signature works, and a different key is rejected."
