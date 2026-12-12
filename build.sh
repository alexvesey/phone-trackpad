#!/bin/sh
# Build trackpad.apk from this folder (no Android Studio, no sudo).
#   sh ~/.local/share/phone-trackpad/build.sh
# The toolchain (~650 MB unpacked) lives in ~/.cache/android-build and is
# downloaded again (checksums verified) if it has been deleted:
#   rm -rf ~/.cache/android-build
# phone-touch.py installs/updates the APK on the phone when it's plugged in.
set -eu

HERE=$(cd "$(dirname "$0")" && pwd)
TC="$HOME/.cache/android-build"
BT="$TC/android-16"             # build-tools 36.0.0 unpacks to this name
PLATFORM="$TC/android-36/android.jar"
REPO=https://dl.google.com/android/repository
VERSION_CODE=$(date +%s)        # newer every build, so updates install

fetch() {  # url file sha1
    curl -fsSL -o "$2" "$1"
    echo "$3  $2" | sha1sum -c --quiet
}

if [ ! -x "$BT/d8" ] || [ ! -f "$PLATFORM" ] || ! ls -d "$TC"/jdk-* >/dev/null 2>&1; then
    echo "Fetching toolchain into $TC ..."
    mkdir -p "$TC/dl"
    cd "$TC/dl"
    fetch $REPO/build-tools_r36_linux.zip bt.zip b0b6376977657e8ad9b969bacf4093601da2c6fb
    fetch $REPO/platform-36_r02.zip plat.zip 2c1a80dd4d9f7d0e6dd336ec603d9b5c55a6f576
    meta=$(curl -fsSL "https://api.adoptium.net/v3/assets/latest/21/hotspot?os=linux&architecture=x64&image_type=jdk&vendor=eclipse")
    url=$(printf '%s' "$meta" | python3 -I -c 'import json,sys; print(json.load(sys.stdin)[0]["binary"]["package"]["link"])')
    sum=$(printf '%s' "$meta" | python3 -I -c 'import json,sys; print(json.load(sys.stdin)[0]["binary"]["package"]["checksum"])')
    curl -fsSL -o jdk.tar.gz "$url"
    echo "$sum  jdk.tar.gz" | sha256sum -c --quiet
    cd "$TC"
    rm -rf android-16 android-36 jdk-*
    unzip -q dl/bt.zip && unzip -q dl/plat.zip && tar xzf dl/jdk.tar.gz
    rm -rf dl
fi

JDK=$(ls -d "$TC"/jdk-* | head -n1)
export JAVA_HOME="$JDK" PATH="$JDK/bin:$PATH"

OUT="$TC/out"
rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex"

"$BT/aapt2" link -o "$OUT/base.apk" -I "$PLATFORM" \
    --manifest "$HERE/AndroidManifest.xml" \
    --min-sdk-version 34 --target-sdk-version 36 \
    --version-code "$VERSION_CODE" --version-name "1.0.$VERSION_CODE"

javac -Xlint:-options --release 17 -cp "$PLATFORM" -d "$OUT/classes" \
    $(find "$HERE/src" -name '*.java')

"$BT/d8" --release --min-api 34 --lib "$PLATFORM" --output "$OUT/dex" \
    $(find "$OUT/classes" -name '*.class')

cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -j "$OUT/unsigned.apk" classes.dex)
"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

KS="$HERE/trackpad.keystore"   # keep it: updates must be signed with the same key
if [ ! -f "$KS" ]; then
    keytool -genkeypair -keystore "$KS" -storepass trackpad -keypass trackpad \
        -alias trackpad -keyalg RSA -keysize 2048 -validity 36500 \
        -dname "CN=Phone trackpad" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:trackpad --key-pass pass:trackpad \
    --out "$HERE/trackpad.apk" "$OUT/aligned.apk"
rm -f "$HERE/trackpad.apk.idsig"
echo "$VERSION_CODE" >"$HERE/trackpad.version"
echo "built $HERE/trackpad.apk (version $VERSION_CODE)"
