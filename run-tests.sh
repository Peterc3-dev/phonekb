#!/bin/bash
# Compile and run the pure-JVM unit tests for PhoneKB.
#
# These tests cover only framework-independent logic (com.phonekb.HidMap) so
# they run on a plain JDK with no Android SDK, emulator, or device. UI /
# Activity / Bluetooth code is intentionally NOT exercised here.
#
# JUnit 4 + Hamcrest are fetched once into ./.testlibs (gitignored) from Maven
# Central. Override the cache dir with TESTLIBS_DIR if you already have them.
set -e

SRC="$(cd "$(dirname "$0")" && pwd)"
LIBS="${TESTLIBS_DIR:-$SRC/.testlibs}"
JUNIT_VER="4.13.2"
HAMCREST_VER="1.3"
JUNIT_JAR="$LIBS/junit-$JUNIT_VER.jar"
HAMCREST_JAR="$LIBS/hamcrest-core-$HAMCREST_VER.jar"

mkdir -p "$LIBS"

fetch() {
    local url="$1" dest="$2"
    [ -f "$dest" ] && return 0
    echo "Fetching $(basename "$dest") ..."
    if command -v curl >/dev/null 2>&1; then
        curl -fsSL "$url" -o "$dest"
    else
        wget -q "$url" -O "$dest"
    fi
}

fetch "https://repo1.maven.org/maven2/junit/junit/$JUNIT_VER/junit-$JUNIT_VER.jar" "$JUNIT_JAR"
fetch "https://repo1.maven.org/maven2/org/hamcrest/hamcrest-core/$HAMCREST_VER/hamcrest-core-$HAMCREST_VER.jar" "$HAMCREST_JAR"

CP="$JUNIT_JAR:$HAMCREST_JAR"
OUT="$SRC/build/test-classes"
rm -rf "$OUT"
mkdir -p "$OUT"

echo "=== Compiling tests ==="
# Compile the production classes under test (pure, no Android) + the tests.
PROD_SRCS=("$SRC/src/com/phonekb/HidMap.java")
TEST_SRCS=$(find "$SRC/test" -name "*.java")
javac -d "$OUT" -cp "$CP" "${PROD_SRCS[@]}" $TEST_SRCS

echo "=== Running tests ==="
# Discover every *Test class compiled above and hand them to JUnitCore.
TEST_CLASSES=$(cd "$OUT" && find . -name "*Test.class" \
    | sed 's|^\./||; s|/|.|g; s|\.class$||')
java -cp "$OUT:$CP" org.junit.runner.JUnitCore $TEST_CLASSES
