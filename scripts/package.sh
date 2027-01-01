#!/usr/bin/env bash
# Builds the signed app bundle for Google Play, and a signed APK to try on a phone first.
#   ANDROID_HOME=<sdk> scripts/package.sh KEY_DIR OUT_DIR
# KEY_DIR lies outside the repository and holds unilingo-release.jks and password.txt.
set -euo pipefail
cd "$(dirname "$0")/.."
root="$PWD" key="$(realpath "$1")" out="$(realpath -m "$2")"
: "${ANDROID_HOME:?set ANDROID_HOME}"
case "$key/ $out/" in *"$root/"*) echo "keep the key and the package outside the repository"; exit 1 ;; esac
[ -z "$(git status --porcelain)" ] || { echo "commit first: the public source must match the app"; exit 1; }
[ ! -e "$out" ] || { echo "$out exists already"; exit 1; }
tools="$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)"
name="lingohawk-$(sed -n 's/.*versionName = "\(.*\)"/\1/p' translator/build.gradle.kts)"
outputs=translator/build/outputs

./gradlew --console=plain -q :translator:bundleRelease :translator:assembleRelease
mkdir -p "$out"
jarsigner -keystore "$key/unilingo-release.jks" -storepass:file "$key/password.txt" -sigalg SHA256withRSA -digestalg SHA-256 \
  -signedjar "$out/$name.aab" "$outputs/bundle/release/translator-release.aab" unilingo > /dev/null
jarsigner -verify "$out/$name.aab" | grep "jar verified"
"$tools/zipalign" -P 16 4 "$outputs/apk/release/translator-release-unsigned.apk" "$out/unsigned.apk"
"$tools/apksigner" sign --ks "$key/unilingo-release.jks" --ks-key-alias unilingo --ks-pass "file:$key/password.txt" --out "$out/$name.apk" "$out/unsigned.apk"
rm -f "$out/unsigned.apk" "$out/$name.apk.idsig"
"$tools/apksigner" verify --print-certs "$out/$name.apk" | grep "SHA-256"
"$tools/aapt2" dump badging "$out/$name.apk" | grep -E "^package|^targetSdk"
