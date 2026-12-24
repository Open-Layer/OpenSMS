#!/usr/bin/env bash
# Signs the APK and the bundle of a version, and checks that both have the expected key.
# It is outside Gradle so that the code of the build never sees the key. See docs/releases.md.
#
# Usage: sign-release.sh <unsigned APK> <unsigned bundle> <output folder>
set -euo pipefail

apk=$1
bundle=$2
out=$3

: "${ANDROID_HOME:?}"
: "${SIGNING_KEYSTORE_BASE64:?The secret with the key is missing}"
: "${SIGNING_KEYSTORE_PASSWORD:?The secret with the password is missing}"
: "${SIGNING_CERTIFICATE_SHA256:?The variable with the fingerprint is missing}"

key_alias=opensms
tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -n 1)

private=$(mktemp -d)
trap 'rm -rf "$private"' EXIT
keystore=$private/opensms.p12
printf '%s' "$SIGNING_KEYSTORE_BASE64" | base64 --decode >"$keystore"

fail() {
    echo "error: $*" >&2
    exit 1
}

# keytool writes the fingerprint in capital letters and with colons. The other tools do not.
fingerprint() {
    tr -d ':' | tr '[:upper:]' '[:lower:]' | grep -oE '\b[0-9a-f]{64}\b' | sort -u
}

package=$("$tools/aapt2" dump badging "$apk")
grep -q "^package: name='app.opensms' " <<<"$package" || fail "the APK is not app.opensms"
if grep -q '^application-debuggable' <<<"$package"; then fail "the APK is a debug build"; fi
version=$(sed -nE "s/^package: .* versionName='([^']+)'.*/\1/p" <<<"$package")
[[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?$ ]] || fail "$version is not a SemVer version"

mkdir -p "$out"
signed_apk=$out/opensms-$version.apk
signed_bundle=$out/opensms-$version.aab

"$tools/zipalign" -c -P 16 4 "$apk" || fail "the APK is not aligned"
"$tools/apksigner" sign --ks "$keystore" --ks-type PKCS12 --ks-key-alias "$key_alias" \
    --ks-pass env:SIGNING_KEYSTORE_PASSWORD --v4-signing-enabled false --out "$signed_apk" "$apk"
# apksigner cannot sign bundles.
jarsigner -keystore "$keystore" -storetype PKCS12 -storepass:env SIGNING_KEYSTORE_PASSWORD \
    -sigalg SHA256withRSA -digestalg SHA-256 -signedjar "$signed_bundle" "$bundle" "$key_alias" >/dev/null

expected=$(fingerprint <<<"$SIGNING_CERTIFICATE_SHA256") || fail "the fingerprint is not a SHA-256"
apk_key=$("$tools/apksigner" verify --print-certs "$signed_apk" | grep 'certificate SHA-256' | fingerprint) || true
bundle_key=$(keytool -printcert -jarfile "$signed_bundle" | grep 'SHA256:' | fingerprint) || true
# jarsigner does not fail with a bundle that has no signature.
bundle_check=$(jarsigner -J-Duser.language=en -verify "$signed_bundle")
grep -q 'jar verified' <<<"$bundle_check" || fail "the signature of the bundle is not valid"
if [[ $apk_key != "$expected" || $bundle_key != "$expected" ]]; then
    rm -f "$signed_apk" "$signed_bundle"
    fail "this is not the key of OpenSMS: expected $expected, but the APK has $apk_key and the bundle $bundle_key"
fi

(cd "$out" && shasum -a 256 "opensms-$version.apk" "opensms-$version.aab" >SHA256SUMS)
echo "OpenSMS $version, signed with $expected"
cat "$out/SHA256SUMS"
