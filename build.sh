#!/bin/bash
set -e

SDK="$HOME/Android/Sdk"
BT="$SDK/build-tools/36.1.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
SRC="$(cd "$(dirname "$0")" && pwd)"
OUT="$SRC/build"

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/obj" "$OUT/apk" "$OUT/res_compiled"

echo "=== Compile resources ==="
"$BT/aapt2" compile --dir "$SRC/res" -o "$OUT/res_compiled/"

echo "=== Link resources ==="
"$BT/aapt2" link \
    -o "$OUT/apk/base.apk" \
    -I "$PLATFORM" \
    --manifest "$SRC/AndroidManifest.xml" \
    --java "$OUT/gen" \
    --auto-add-overlay \
    "$OUT/res_compiled/"*.flat

echo "=== Compile Java ==="
javac -source 11 -target 11 \
    -classpath "$PLATFORM" \
    -d "$OUT/obj" \
    -sourcepath "$SRC/src:$OUT/gen" \
    "$SRC/src/com/phonekb/MainActivity.java" \
    "$OUT/gen/com/phonekb/R.java"

echo "=== DEX ==="
mkdir -p "$OUT/dex"
"$BT/d8" --release --output "$OUT/dex" \
    --lib "$PLATFORM" \
    $(find "$OUT/obj" -name "*.class")

echo "=== Pack APK ==="
cd "$OUT/apk"
cp "$OUT/dex/classes.dex" .
mkdir -p assets
cp "$SRC/assets/"* assets/
zip -u base.apk classes.dex assets/*
cd "$SRC"

echo "=== Align ==="
"$BT/zipalign" -f -p 4 "$OUT/apk/base.apk" "$OUT/apk/aligned.apk"

echo "=== Sign ==="
# Generate debug keystore if needed
KEYSTORE="/tmp/phonekb-debug.keystore"
if [ ! -f "$KEYSTORE" ]; then
    keytool -genkey -v -keystore "$KEYSTORE" \
        -storepass android -keypass android \
        -alias debug -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=PhoneKB,O=PhoneKB,C=US"
fi

"$BT/apksigner" sign \
    --ks "$KEYSTORE" \
    --ks-pass pass:android \
    --key-pass pass:android \
    --ks-key-alias debug \
    --out "$OUT/PhoneKB.apk" \
    "$OUT/apk/aligned.apk"

echo ""
echo "=== BUILD COMPLETE ==="
echo "APK: $OUT/PhoneKB.apk"
ls -lh "$OUT/PhoneKB.apk"
