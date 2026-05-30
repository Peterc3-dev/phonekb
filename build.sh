#!/bin/bash
set -e

# --- SDK location ---------------------------------------------------------
# Honour the standard Android env vars first, then fall back to ~/Android/Sdk.
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
if [ ! -d "$SDK" ]; then
    echo "error: Android SDK not found. Set ANDROID_SDK_ROOT or install to ~/Android/Sdk" >&2
    exit 1
fi

# --- build-tools ----------------------------------------------------------
# Pin with BUILD_TOOLS_VERSION, otherwise auto-pick the highest installed.
if [ -n "$BUILD_TOOLS_VERSION" ]; then
    BT="$SDK/build-tools/$BUILD_TOOLS_VERSION"
else
    BT="$SDK/build-tools/$(ls "$SDK/build-tools" 2>/dev/null | sort -V | tail -1)"
fi
if [ ! -x "$BT/aapt2" ]; then
    echo "error: no usable build-tools under $SDK/build-tools (looked for $BT)" >&2
    exit 1
fi

# --- compile platform -----------------------------------------------------
# Pin with COMPILE_SDK (e.g. android-34), otherwise auto-pick the highest.
if [ -n "$COMPILE_SDK" ]; then
    PLATFORM="$SDK/platforms/$COMPILE_SDK/android.jar"
else
    PLATFORM="$SDK/platforms/$(ls "$SDK/platforms" 2>/dev/null | sort -V | tail -1)/android.jar"
fi
if [ ! -f "$PLATFORM" ]; then
    echo "error: no platform android.jar found (looked for $PLATFORM)" >&2
    exit 1
fi

echo "Using build-tools: $BT"
echo "Using platform:    $PLATFORM"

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
    "$SRC/src/com/phonekb/HidMap.java" \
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
# Add the dex + assets into the aapt2-produced base.apk (a zip). Prefer the
# `zip` CLI; fall back to the JDK's `jar` (always present) when zip is missing.
if command -v zip >/dev/null 2>&1; then
    zip -u base.apk classes.dex assets/*
else
    echo "(zip not found — using jar to update the archive)"
    jar -uf base.apk classes.dex assets/*
fi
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
